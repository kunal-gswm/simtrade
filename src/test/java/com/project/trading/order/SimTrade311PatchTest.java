package com.project.trading.order;

import com.project.trading.DBCreator;
import com.project.trading.dao.HoldingDAO;
import com.project.trading.dao.TradeDAO;
import com.project.trading.dao.UserDAO;
import com.project.trading.exception.InsufficientBalanceException;
import com.project.trading.marketdata.model.MarketDataSource;
import com.project.trading.marketdata.model.MarketQuote;
import com.project.trading.order.dao.FillDAO;
import com.project.trading.order.dao.OrderDAO;
import com.project.trading.order.dao.ReservationDAO;
import com.project.trading.order.engine.PaperExecutionEngine;
import com.project.trading.order.model.Order;
import com.project.trading.order.model.OrderSide;
import com.project.trading.order.model.OrderStatus;
import com.project.trading.order.model.OrderType;
import com.project.trading.order.model.OrderValidity;
import com.project.trading.order.service.OrderService;
import com.project.trading.order.service.SimulationCostModel;
import com.project.trading.service.PortfolioService;
import com.project.trading.util.DBConnection;
import com.project.trading.util.LoginRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SimTrade 3.1.1 Pre-Commit Patch Regression Tests:
 * - ORD-CACHE-01: Per-stock generation coordination prevents lost-update race on activeStockIds
 * - ORD-FEE-01: STOP_LOSS_MARKET BUY includes 1% slippage buffer + estimated fees
 * - SEC-CACHE-01: LoginRateLimiter bounded periodic eviction & clean shutdown
 */
public class SimTrade311PatchTest {

    private OrderDAO orderDAO;
    private ReservationDAO reservationDAO;
    private PortfolioService portfolioService;
    private SimulationCostModel costModel;

    @BeforeEach
    public void setup() throws Exception {
        DBCreator.main(null);
        orderDAO = new OrderDAO();
        reservationDAO = new ReservationDAO();
        portfolioService = new PortfolioService();
        costModel = new SimulationCostModel();
    }

    private MarketQuote createQuote(long stockId, String symbol, BigDecimal ltp) {
        return new MarketQuote(
                stockId, symbol, "NSE", "NSE_EQ", MarketDataSource.LIVE_PROVIDER,
                Instant.now(), Instant.now(), ltp, ltp, ltp, ltp, ltp,
                10000L, ltp.subtract(new BigDecimal("0.05")), 100,
                ltp.add(new BigDecimal("0.05")), 100, false, "VALID"
        );
    }

    // ── ORD-CACHE-01 Tests ────────────────────────────────────────────────

    @Test
    public void testORDCACHE01_ConcurrentOrderPlacementDuringEmptyLookupIsNotEvicted() throws Exception {
        CountDownLatch lookupReturnedEmpty = new CountDownLatch(1);
        CountDownLatch proceedWithRemoval = new CountDownLatch(1);

        PaperExecutionEngine engine = new PaperExecutionEngine() {
            @Override
            protected List<Order> queryActiveOrdersForStock(Connection c, long stockId) throws SQLException {
                List<Order> res = super.queryActiveOrdersForStock(c, stockId);
                if (res.isEmpty() && stockId == 1L && lookupReturnedEmpty.getCount() > 0) {
                    lookupReturnedEmpty.countDown();
                    try {
                        assertTrue(proceedWithRemoval.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return res;
            }
        };

        engine.start();
        try {
            // 1. Stock 1 has an active cached entry
            engine.markStockActive(1L);
            assertTrue(engine.isStockCachedActive(1L));

            OrderService customOrderService = new OrderService(
                    orderDAO, reservationDAO, new FillDAO(), new UserDAO(),
                    new HoldingDAO(), new com.project.trading.dao.StockDAO(), engine);

            ExecutorService executor = Executors.newSingleThreadExecutor();
            // 2. Tick thread begins empty DB lookup and pauses right after query returns []
            Future<?> tickFuture = executor.submit(() ->
                    engine.evaluateEligibleOrders(createQuote(1L, "RELIANCE", new BigDecimal("2850.00"))));

            assertTrue(lookupReturnedEmpty.await(5, TimeUnit.SECONDS), "Tick thread must reach empty lookup barrier");

            // 3 & 4. Concurrent order placement inserts a new active LIMIT order & calls markStockActive(1L)
            Order limitBuy = new Order();
            limitBuy.setUserId(2L);
            limitBuy.setStockId(1L);
            limitBuy.setSide(OrderSide.BUY);
            limitBuy.setOrderType(OrderType.LIMIT);
            limitBuy.setQuantity(5);
            limitBuy.setRemainingQuantity(5);
            limitBuy.setLimitPrice(new BigDecimal("2800.00"));
            limitBuy.setValidity(OrderValidity.DAY);
            Order placed = customOrderService.placeOrder(limitBuy);

            // 5. Original tick lookup completes
            proceedWithRemoval.countDown();
            tickFuture.get(5, TimeUnit.SECONDS);
            executor.shutdownNow();

            // 6. Verify Stock 1 remains active in cache!
            assertTrue(engine.isStockCachedActive(1L),
                    "Generation check must prevent stale tick lookup from evicting newly placed stock");

            // 7. Subsequent favorable tick evaluates and fills the new order
            engine.evaluateEligibleOrders(createQuote(1L, "RELIANCE", new BigDecimal("2795.00")));
            try (Connection c = DBConnection.getConnection()) {
                Order after = orderDAO.findById(c, placed.getId());
                assertEquals(OrderStatus.FILLED, after.getStatus(), "Subsequent tick must evaluate and fill order");
            }
        } finally {
            engine.stop();
        }
    }

    @Test
    public void testORDCACHE01_RestartReconstructionAndShutdownSafety() throws Exception {
        PaperExecutionEngine engine = new PaperExecutionEngine();
        OrderService customOrderService = new OrderService(
                orderDAO, reservationDAO, new FillDAO(), new UserDAO(),
                new HoldingDAO(), new com.project.trading.dao.StockDAO(), engine);

        // Place active order before engine starts
        Order limitBuy = new Order();
        limitBuy.setUserId(2L);
        limitBuy.setStockId(2L); // TCS
        limitBuy.setSide(OrderSide.BUY);
        limitBuy.setOrderType(OrderType.LIMIT);
        limitBuy.setQuantity(2);
        limitBuy.setRemainingQuantity(2);
        limitBuy.setLimitPrice(new BigDecimal("3850.00"));
        limitBuy.setValidity(OrderValidity.DAY);
        Order placed = customOrderService.placeOrder(limitBuy);

        // Start reconstructs cache from persistent open orders
        engine.start();
        assertTrue(engine.isStockCachedActive(2L));

        // Stop clears cache and blocks onQuote callbacks
        engine.stop();
        assertFalse(engine.isRunning());
        assertFalse(engine.isStockCachedActive(2L));

        // Quote delivered after stop() must NOT fill order
        engine.onQuote(createQuote(2L, "TCS", new BigDecimal("3800.00")));
        try (Connection c = DBConnection.getConnection()) {
            assertEquals(OrderStatus.OPEN, orderDAO.findById(c, placed.getId()).getStatus());
        }

        // Restart reconstructs from DB again and fills on quote
        engine.start();
        assertTrue(engine.isStockCachedActive(2L));
        engine.onQuote(createQuote(2L, "TCS", new BigDecimal("3800.00")));
        try (Connection c = DBConnection.getConnection()) {
            assertEquals(OrderStatus.FILLED, orderDAO.findById(c, placed.getId()).getStatus());
        } finally {
            engine.stop();
        }
    }

    // ── ORD-FEE-01 Tests ──────────────────────────────────────────────────

    @Test
    public void testORDFEE01_StopLossMarketBuyIncludesBufferAndFees() throws Exception {
        OrderService orderService = new OrderService();

        // User 3 (priya) has ₹21,600.00 cash.
        // SL-M BUY 14 shares @ trigger 1500.00 = 21,000.00 turnover.
        // 1% buffer = 21,210.00 + fees(21,000) = 21,210 + 7.02 = 21,217.02 <= 21,600.00 -> ACCEPTED
        Order slmOk = new Order();
        slmOk.setUserId(3L);
        slmOk.setStockId(3L);
        slmOk.setSide(OrderSide.BUY);
        slmOk.setOrderType(OrderType.STOP_LOSS_MARKET);
        slmOk.setQuantity(14);
        slmOk.setRemainingQuantity(14);
        slmOk.setTriggerPrice(new BigDecimal("1500.00"));
        slmOk.setValidity(OrderValidity.DAY);

        Order placed = orderService.placeOrder(slmOk);
        BigDecimal turnover14 = new BigDecimal("21000.00");
        BigDecimal expectedRes = turnover14.multiply(new BigDecimal("1.01")).setScale(2, RoundingMode.HALF_UP)
                .add(costModel.calculateTotalFees(turnover14));
        assertEquals(expectedRes, portfolioService.getSummaryForUser(3L).reservedCash);

        // Cancel before trigger -> releases full reservation
        orderService.cancelOrder(placed.getId(), 3L);
        assertEquals(0, BigDecimal.ZERO.compareTo(portfolioService.getSummaryForUser(3L).reservedCash));

        // SL-M BUY 144 shares @ trigger 149.00 = 21,456.00 turnover (< 21,600)
        // With 1% buffer (21,670.56) + fees > 21,600.00 -> MUST REJECT!
        Order slmInsufficient = new Order();
        slmInsufficient.setUserId(3L);
        slmInsufficient.setStockId(3L);
        slmInsufficient.setSide(OrderSide.BUY);
        slmInsufficient.setOrderType(OrderType.STOP_LOSS_MARKET);
        slmInsufficient.setQuantity(144);
        slmInsufficient.setRemainingQuantity(144);
        slmInsufficient.setTriggerPrice(new BigDecimal("149.00"));
        slmInsufficient.setValidity(OrderValidity.DAY);

        assertThrows(InsufficientBalanceException.class, () -> orderService.placeOrder(slmInsufficient));
    }

    @Test
    public void testORDFEE01_StopLossMarketBuyTriggersAndFillsWithAdverseSlippage() throws Exception {
        PaperExecutionEngine engine = new PaperExecutionEngine();
        OrderService orderService = new OrderService(
                orderDAO, reservationDAO, new FillDAO(), new UserDAO(),
                new HoldingDAO(), new com.project.trading.dao.StockDAO(), engine);

        Order slm = new Order();
        slm.setUserId(3L);
        slm.setStockId(3L);
        slm.setSide(OrderSide.BUY);
        slm.setOrderType(OrderType.STOP_LOSS_MARKET);
        slm.setQuantity(14);
        slm.setRemainingQuantity(14);
        slm.setTriggerPrice(new BigDecimal("1500.00"));
        slm.setValidity(OrderValidity.DAY);
        Order placed = orderService.placeOrder(slm);

        // Trigger at 1500.00 -> executes with 2 bps slippage (1500.05 ask + slippage)
        engine.evaluateEligibleOrders(createQuote(3L, "INFY", new BigDecimal("1500.00")));

        var summary = portfolioService.getSummaryForUser(3L);
        assertTrue(summary.cash.compareTo(BigDecimal.ZERO) >= 0);
        assertTrue(summary.availableCash.compareTo(BigDecimal.ZERO) >= 0);
        assertEquals(0, BigDecimal.ZERO.compareTo(summary.reservedCash));
        try (Connection c = DBConnection.getConnection()) {
            assertEquals(OrderStatus.FILLED, orderDAO.findById(c, placed.getId()).getStatus());
        }
    }

    // ── SEC-CACHE-01 Tests ────────────────────────────────────────────────

    @Test
    public void testSECCACHE01_EvictsExpiredEntriesPreservesActiveAndCleanShutdown() {
        LoginRateLimiter limiter = new LoginRateLimiter(3, 5, 60);
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

        // Record expired entries at t0
        limiter.recordFailure("oldUser1", "10.0.0.1", t0);
        limiter.recordFailure("oldUser2", "10.0.0.1", t0);

        // Record active entries at t0 + 50s
        Instant tActive = t0.plusSeconds(50);
        limiter.recordFailure("activeUser", "10.0.0.2", tActive);
        limiter.recordFailure("activeUser", "10.0.0.2", tActive);
        limiter.recordFailure("activeUser", "10.0.0.2", tActive);

        // Evict at t0 + 65s: oldUser1/2 & 10.0.0.1 expired (>60s), activeUser & 10.0.0.2 still active (15s old)
        int removed = limiter.evictExpiredEntries(t0.plusSeconds(65));
        assertEquals(3, removed, "2 expired user-IP entries + 1 expired IP entry must be evicted");
        assertEquals(1, limiter.getTrackedUserIpCount());
        assertEquals(1, limiter.getTrackedIpCount());
        assertTrue(limiter.isBlocked("activeUser", "10.0.0.2", t0.plusSeconds(65)),
                "Active counter must remain enforced after eviction");

        // Verify scheduler start & clean shutdown
        limiter.startEviction(60);
        assertTrue(limiter.isEvictionRunning());
        limiter.shutdown();
        assertFalse(limiter.isEvictionRunning());
    }

    @Test
    public void testSECCACHE01_HardCapBoundsUnexpiredEntries() {
        LoginRateLimiter limiter = new LoginRateLimiter(3, 5, 900, 5);
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

        // Insert 20 distinct unexpired (username, ip) failures within the same active window
        for (int i = 0; i < 20; i++) {
            limiter.recordFailure("user" + i, "10.0.1." + i, t0.plusSeconds(i));
        }

        assertTrue(limiter.getTrackedUserIpCount() <= 5,
                "User-IP map must never exceed hard cap of 5, was " + limiter.getTrackedUserIpCount());
        assertTrue(limiter.getTrackedIpCount() <= 5,
                "IP map must never exceed hard cap of 5, was " + limiter.getTrackedIpCount());
        assertEquals(5, limiter.getTrackedUserIpCount());
        assertEquals(5, limiter.getTrackedIpCount());
    }
}
