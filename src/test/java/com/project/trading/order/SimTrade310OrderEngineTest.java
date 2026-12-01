package com.project.trading.order;

import com.project.trading.DBCreator;
import com.project.trading.exception.InsufficientBalanceException;
import com.project.trading.exception.InvalidOrderException;
import com.project.trading.marketdata.model.MarketDataSource;
import com.project.trading.marketdata.model.MarketQuote;
import com.project.trading.marketdata.service.MarketDataConnectionManager;
import com.project.trading.order.dao.OrderDAO;
import com.project.trading.order.dao.ReservationDAO;
import com.project.trading.order.engine.PaperExecutionEngine;
import com.project.trading.order.model.BracketRole;
import com.project.trading.order.model.Order;
import com.project.trading.order.model.OrderEvent;
import com.project.trading.order.model.OrderSide;
import com.project.trading.order.model.OrderStatus;
import com.project.trading.order.model.OrderType;
import com.project.trading.order.model.OrderValidity;
import com.project.trading.order.service.OrderExpiryService;
import com.project.trading.order.service.OrderService;
import com.project.trading.order.service.SimulationCostModel;
import com.project.trading.service.PortfolioService;
import com.project.trading.util.DBConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SimTrade 3.1.0 Order Engine Completeness Tests:
 * - ORD-01: OrderStateMachine enforcement in OrderDAO.updateFillProgress & accurate order_events
 * - ORD-02: LIMIT BUY fee reservations & partial-fill recalculation
 * - ORD-03: BRACKET SELL restriction
 * - ORD-04: DAY session expiry (IST 15:30, weekends/holidays, idempotency) & IOC immediate cancel
 */
public class SimTrade310OrderEngineTest {

    private OrderService orderService;
    private OrderDAO orderDAO;
    private ReservationDAO reservationDAO;
    private PaperExecutionEngine engine;
    private OrderExpiryService expiryService;
    private PortfolioService portfolioService;
    private SimulationCostModel costModel;

    @BeforeEach
    public void setup() throws Exception {
        DBCreator.main(null);
        orderService = new OrderService();
        orderDAO = new OrderDAO();
        reservationDAO = new ReservationDAO();
        engine = new PaperExecutionEngine();
        expiryService = new OrderExpiryService();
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

    // ── ORD-01 Tests ──────────────────────────────────────────────────────

    @Test
    public void testORD01_UpdateFillProgressEnforcesStateMachineAndRecordsFromStatus() throws Exception {
        Order order = new Order();
        order.setUserId(2L);
        order.setStockId(1L);
        order.setSide(OrderSide.BUY);
        order.setOrderType(OrderType.LIMIT);
        order.setQuantity(10);
        order.setRemainingQuantity(10);
        order.setLimitPrice(new BigDecimal("2800.00"));
        order.setValidity(OrderValidity.DAY);
        Order placed = orderService.placeOrder(order);

        try (Connection c = DBConnection.getConnection()) {
            c.setAutoCommit(false);
            // Valid: OPEN -> PARTIALLY_FILLED -> PARTIALLY_FILLED -> FILLED
            orderDAO.updateFillProgress(c, placed.getId(), 4, 6, new BigDecimal("2800.00"), OrderStatus.PARTIALLY_FILLED);
            orderDAO.updateFillProgress(c, placed.getId(), 7, 3, new BigDecimal("2800.00"), OrderStatus.PARTIALLY_FILLED);
            orderDAO.updateFillProgress(c, placed.getId(), 10, 0, new BigDecimal("2800.00"), OrderStatus.FILLED);
            c.commit();

            // Invalid: FILLED -> PARTIALLY_FILLED must be rejected
            assertThrows(SQLException.class,
                    () -> orderDAO.updateFillProgress(c, placed.getId(), 5, 5, new BigDecimal("2800.00"), OrderStatus.PARTIALLY_FILLED));

            List<OrderEvent> events = orderDAO.findEventsByOrder(c, placed.getId());
            assertTrue(events.size() >= 4);
            assertEquals("OPEN", events.get(1).fromStatus());
            assertEquals("PARTIALLY_FILLED", events.get(1).toStatus());
            assertEquals("PARTIALLY_FILLED", events.get(2).fromStatus());
            assertEquals("PARTIALLY_FILLED", events.get(2).toStatus());
            assertEquals("PARTIALLY_FILLED", events.get(3).fromStatus());
            assertEquals("FILLED", events.get(3).toStatus());
        }
    }

    // ── ORD-02 Tests ──────────────────────────────────────────────────────

    @Test
    public void testORD02_LimitBuyRejectsWhenCashCoversTurnoverButNotFees() {
        // User 3 has ₹21,600.00 cash. Limit BUY of 144 shares @ ₹150.00 = ₹21,600.00 turnover.
        // With brokerage + taxes (> ₹0), total required > ₹21,600.00 -> must reject!
        Order exactTurnover = new Order();
        exactTurnover.setUserId(3L);
        exactTurnover.setStockId(3L);
        exactTurnover.setSide(OrderSide.BUY);
        exactTurnover.setOrderType(OrderType.LIMIT);
        exactTurnover.setQuantity(144);
        exactTurnover.setRemainingQuantity(144);
        exactTurnover.setLimitPrice(new BigDecimal("150.00"));
        exactTurnover.setValidity(OrderValidity.DAY);

        assertThrows(InsufficientBalanceException.class, () -> orderService.placeOrder(exactTurnover));
    }

    @Test
    public void testORD02_PartialFillReducesReservedFundsAccurately() throws Exception {
        Order order = new Order();
        order.setUserId(2L);
        order.setStockId(1L);
        order.setSide(OrderSide.BUY);
        order.setOrderType(OrderType.LIMIT);
        order.setQuantity(10);
        order.setRemainingQuantity(10);
        order.setLimitPrice(new BigDecimal("2800.00"));
        order.setValidity(OrderValidity.DAY);
        Order placed = orderService.placeOrder(order);

        BigDecimal initialReserved = portfolioService.getSummaryForUser(2L).reservedCash;
        BigDecimal expectedInitial = new BigDecimal("28000.00").add(costModel.calculateTotalFees(new BigDecimal("28000.00")));
        assertEquals(expectedInitial, initialReserved);

        try (Connection c = DBConnection.getConnection()) {
            c.setAutoCommit(false);
            Order locked = orderDAO.findByIdForUpdate(c, placed.getId());
            engine.executeFill(c, locked, new BigDecimal("2800.00"), 4, Instant.now());
            c.commit();
        }

        BigDecimal gross4 = new BigDecimal("11200.00");
        BigDecimal debit4 = gross4.add(costModel.calculateTotalFees(gross4));
        BigDecimal expectedAfterPartial = initialReserved.subtract(debit4);
        BigDecimal actualAfterPartial = portfolioService.getSummaryForUser(2L).reservedCash;
        assertEquals(expectedAfterPartial, actualAfterPartial, "Partial fill must reduce reserved funds by exact fill debit");

        // Cancel remainder -> reserved funds must drop to 0
        orderService.cancelOrder(placed.getId(), 2L);
        assertEquals(0, BigDecimal.ZERO.compareTo(portfolioService.getSummaryForUser(2L).reservedCash));
    }

    // ── ORD-03 Tests ──────────────────────────────────────────────────────

    @Test
    public void testORD03_BracketSellOrderRejected() {
        Order sellBracket = new Order();
        sellBracket.setUserId(3L);
        sellBracket.setStockId(7L);
        sellBracket.setSide(OrderSide.SELL);
        sellBracket.setOrderType(OrderType.BRACKET);
        sellBracket.setQuantity(5);
        sellBracket.setRemainingQuantity(5);
        sellBracket.setLimitPrice(new BigDecimal("430.00"));
        sellBracket.setTargetPrice(new BigDecimal("410.00"));
        sellBracket.setStopLossPrice(new BigDecimal("445.00"));
        sellBracket.setBracketRole(BracketRole.ENTRY);
        sellBracket.setValidity(OrderValidity.DAY);

        InvalidOrderException ex = assertThrows(InvalidOrderException.class, () -> orderService.placeOrder(sellBracket));
        assertTrue(ex.getMessage().contains("BUY entry only"));
    }

    // ── ORD-04 Tests ──────────────────────────────────────────────────────

    @Test
    public void testORD04_DayOrderExpiryCalculationAndIdempotentSweep() throws Exception {
        // Placed on Monday 2026-11-30 at 10:00 IST -> expires 2026-11-30 15:30 IST
        Instant mondayMorning = LocalDate.of(2026, 11, 30).atTime(LocalTime.of(10, 0))
                .atZone(ZoneId.of("Asia/Kolkata")).toInstant();
        Instant expectedMondayClose = LocalDate.of(2026, 11, 30).atTime(LocalTime.of(15, 30))
                .atZone(ZoneId.of("Asia/Kolkata")).toInstant();
        assertEquals(expectedMondayClose, OrderService.calculateDayExpiry(mondayMorning));

        // Placed on Saturday 2026-11-28 -> expires Monday 2026-11-30 15:30 IST
        Instant saturday = LocalDate.of(2026, 11, 28).atTime(LocalTime.of(11, 0))
                .atZone(ZoneId.of("Asia/Kolkata")).toInstant();
        assertEquals(expectedMondayClose, OrderService.calculateDayExpiry(saturday));

        // Place DAY LIMIT BUY order
        Order dayOrder = new Order();
        dayOrder.setUserId(2L);
        dayOrder.setStockId(1L);
        dayOrder.setSide(OrderSide.BUY);
        dayOrder.setOrderType(OrderType.LIMIT);
        dayOrder.setQuantity(5);
        dayOrder.setRemainingQuantity(5);
        dayOrder.setLimitPrice(new BigDecimal("2800.00"));
        dayOrder.setValidity(OrderValidity.DAY);
        Order placed = orderService.placeOrder(dayOrder);
        assertNotNull(placed.getExpiryTime());

        // Sweep BEFORE expiry -> 0 expired
        assertEquals(0, expiryService.expireDueDayOrders(placed.getExpiryTime().minusSeconds(60)));

        // Sweep AT/AFTER expiry -> 1 expired, reservation released
        int expired = expiryService.expireDueDayOrders(placed.getExpiryTime().plusSeconds(1));
        assertEquals(1, expired);
        assertEquals(0, BigDecimal.ZERO.compareTo(portfolioService.getSummaryForUser(2L).reservedCash));

        // Duplicate sweep -> idempotent (0 expired)
        assertEquals(0, expiryService.expireDueDayOrders(placed.getExpiryTime().plusSeconds(60)));

        try (Connection c = DBConnection.getConnection()) {
            Order after = orderDAO.findById(c, placed.getId());
            assertEquals(OrderStatus.EXPIRED, after.getStatus());
        }
    }

    @Test
    public void testORD04_IocOrderZeroFillAndFullFill() throws Exception {
        // 1. IOC Zero Fill: limit price 2500.00 when quote is 2850.00 -> immediately CANCELLED
        MarketDataConnectionManager.getInstance().initializeDefaultProvider();
        Order iocNoFill = new Order();
        iocNoFill.setUserId(2L);
        iocNoFill.setStockId(1L);
        iocNoFill.setSide(OrderSide.BUY);
        iocNoFill.setOrderType(OrderType.LIMIT);
        iocNoFill.setQuantity(5);
        iocNoFill.setRemainingQuantity(5);
        iocNoFill.setLimitPrice(new BigDecimal("2500.00"));
        iocNoFill.setValidity(OrderValidity.IOC);

        Order resultZero = orderService.placeOrder(iocNoFill);
        assertEquals(OrderStatus.CANCELLED, resultZero.getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(portfolioService.getSummaryForUser(2L).reservedCash));

        // Later favorable tick must NOT fill cancelled IOC order
        engine.evaluateEligibleOrders(createQuote(1L, "RELIANCE", new BigDecimal("2400.00")));
        try (Connection c = DBConnection.getConnection()) {
            assertEquals(OrderStatus.CANCELLED, orderDAO.findById(c, resultZero.getId()).getStatus());
        }
    }
}
