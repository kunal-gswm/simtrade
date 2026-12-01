package com.project.trading.order.service;

import com.project.trading.order.dao.OrderDAO;
import com.project.trading.order.dao.ReservationDAO;
import com.project.trading.order.model.Order;
import com.project.trading.order.model.OrderSide;
import com.project.trading.order.model.OrderStatus;
import com.project.trading.order.model.OrderValidity;
import com.project.trading.util.DBConnection;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Database-backed scheduler for expiring DAY orders at NSE session close (15:30 IST).
 *
 * Reliability guarantees:
 * - Relies on persisted `orders.expiry_time` in MySQL (survives application restarts).
 * - Uses row-level `FOR UPDATE` locks to prevent races with concurrent fills.
 * - Idempotent: duplicate runs cannot double-expire or double-release reservations.
 */
public class OrderExpiryService {

    private static final OrderExpiryService INSTANCE = new OrderExpiryService();

    private final OrderDAO orderDAO;
    private final ReservationDAO reservationDAO;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ScheduledExecutorService scheduler;

    public static OrderExpiryService getInstance() {
        return INSTANCE;
    }

    public OrderExpiryService() {
        this(new OrderDAO(), new ReservationDAO());
    }

    public OrderExpiryService(OrderDAO orderDAO, ReservationDAO reservationDAO) {
        this.orderDAO = orderDAO;
        this.reservationDAO = reservationDAO;
    }

    public synchronized void start(int intervalSeconds) {
        if (running.compareAndSet(false, true)) {
            scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "OrderExpiryService-Daemon");
                    t.setDaemon(true);
                    return t;
                }
            });
            int interval = intervalSeconds <= 0 ? 30 : intervalSeconds;
            scheduler.scheduleWithFixedDelay(() -> {
                try {
                    expireDueDayOrders(Instant.now());
                } catch (Throwable t) {
                    System.err.println("[OrderExpiryService] Sweep error: " + t.getMessage());
                }
            }, interval, interval, TimeUnit.SECONDS);
        }
    }

    public synchronized void stop() {
        if (running.compareAndSet(true, false)) {
            if (scheduler != null) {
                scheduler.shutdownNow();
                scheduler = null;
            }
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Expires all active DAY orders whose `expiry_time <= now`.
     * Safe under concurrent fills and duplicate scheduler invocations.
     *
     * @return number of orders transitioned to EXPIRED in this sweep.
     */
    public int expireDueDayOrders(Instant now) {
        if (now == null) now = Instant.now();
        int expiredCount = 0;

        List<Order> candidates;
        try (Connection c = DBConnection.getConnection()) {
            candidates = orderDAO.findExpiredDayOrders(c, now);
        } catch (SQLException e) {
            System.err.println("[OrderExpiryService] Failed to query expired DAY orders: " + e.getMessage());
            return 0;
        }

        for (Order candidate : candidates) {
            if (expireSingleOrder(candidate.getId(), now)) {
                expiredCount++;
            }
        }
        return expiredCount;
    }

    private boolean expireSingleOrder(long orderId, Instant now) {
        try (Connection c = DBConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                Order peek = orderDAO.findById(c, orderId);
                if (peek == null || peek.getStatus().isTerminal()) {
                    c.rollback();
                    return false;
                }
                if (peek.getParentOrderId() != null) {
                    orderDAO.findByIdForUpdate(c, peek.getParentOrderId());
                }

                Order order = orderDAO.findByIdForUpdate(c, orderId);
                if (order == null
                        || order.getStatus().isTerminal()
                        || order.getValidity() != OrderValidity.DAY
                        || order.getExpiryTime() == null
                        || order.getExpiryTime().isAfter(now)) {
                    c.rollback();
                    return false;
                }

                orderDAO.updateStatus(c, orderId, OrderStatus.EXPIRED, "DAY order expired at NSE session close");

                if (order.getSide() == OrderSide.BUY) {
                    reservationDAO.releaseReservedFunds(c, orderId);
                } else {
                    reservationDAO.releaseReservedHoldings(c, orderId);
                }

                c.commit();
                return true;
            } catch (SQLException e) {
                c.rollback();
                System.err.println("[OrderExpiryService] Failed to expire order #" + orderId + ": " + e.getMessage());
                return false;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            System.err.println("[OrderExpiryService] DB error expiring order #" + orderId + ": " + e.getMessage());
            return false;
        }
    }
}
