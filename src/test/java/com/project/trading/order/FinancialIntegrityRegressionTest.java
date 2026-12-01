package com.project.trading.order;

import com.project.trading.DBCreator;
import com.project.trading.exception.InsufficientBalanceException;
import com.project.trading.exception.InsufficientHoldingsException;
import com.project.trading.marketdata.model.MarketDataSource;
import com.project.trading.marketdata.model.MarketQuote;
import com.project.trading.order.dao.OrderDAO;
import com.project.trading.order.dao.ReservationDAO;
import com.project.trading.order.engine.PaperExecutionEngine;
import com.project.trading.order.model.BracketRole;
import com.project.trading.order.model.Order;
import com.project.trading.order.model.OrderSide;
import com.project.trading.order.model.OrderStatus;
import com.project.trading.order.model.OrderType;
import com.project.trading.order.model.OrderValidity;
import com.project.trading.order.service.OrderService;
import com.project.trading.service.PortfolioService;
import com.project.trading.service.TradingService;
import com.project.trading.util.DBConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for P0/P1 financial integrity and reservation invariants
 * discovered during the Full Project Engineering & Production Readiness Audit.
 */
public class FinancialIntegrityRegressionTest {

    private OrderService orderService;
    private TradingService tradingService;
    private PaperExecutionEngine engine;
    private OrderDAO orderDAO;
    private ReservationDAO reservationDAO;
    private PortfolioService portfolioService;

    @BeforeEach
    public void setup() throws Exception {
        DBCreator.main(null);
        orderService = new OrderService();
        tradingService = new TradingService();
        engine = new PaperExecutionEngine();
        orderDAO = new OrderDAO();
        reservationDAO = new ReservationDAO();
        portfolioService = new PortfolioService();
    }

    private MarketQuote createQuote(long stockId, String symbol, BigDecimal price) {
        return new MarketQuote(
                stockId, symbol, "NSE", "NSE_EQ", MarketDataSource.LIVE_PROVIDER,
                Instant.now(), Instant.now(),
                price, price, price, price, price,
                10000L, price.subtract(new BigDecimal("0.05")), 500,
                price.add(new BigDecimal("0.05")), 500, false, "VALID"
        );
    }

    @Test
    public void testDoubleSellBlocked_WhenHoldingsReservedByLimitOrder() throws Exception {
        // User 3 (priya) holds 30 shares of Stock 7 (ITC)
        Order limitSell = new Order();
        limitSell.setUserId(3L);
        limitSell.setStockId(7L);
        limitSell.setSide(OrderSide.SELL);
        limitSell.setOrderType(OrderType.LIMIT);
        limitSell.setQuantity(20);
        limitSell.setRemainingQuantity(20);
        limitSell.setLimitPrice(new BigDecimal("450.00"));
        limitSell.setValidity(OrderValidity.DAY);
        orderService.placeOrder(limitSell);

        // Attempt to sell 15 shares via TradingService.sell() (only 10 are unreserved)
        InsufficientHoldingsException ex = assertThrows(InsufficientHoldingsException.class,
                () -> tradingService.sell(3L, 7L, 15));
        assertTrue(ex.getMessage().contains("10") || ex.getMessage().toLowerCase().contains("insufficient"),
                "Must report only 10 available shares: " + ex.getMessage());

        // Selling the 10 unreserved shares must succeed
        assertDoesNotThrow(() -> tradingService.sell(3L, 7L, 10));

        var summary = portfolioService.getSummaryForUser(3L);
        var itc = summary.rows.stream().filter(r -> r.stockId == 7L).findFirst().orElseThrow();
        assertEquals(20, itc.quantity);
        assertEquals(20, itc.reservedQuantity);
        assertEquals(0, itc.availableQuantity);
    }

    @Test
    public void testDoubleSpendBlocked_WhenCashReservedByLimitOrder() throws Exception {
        // User 3 has 21,600.00 cash; reserve 14,000.00 in a LIMIT BUY
        Order limitBuy = new Order();
        limitBuy.setUserId(3L);
        limitBuy.setStockId(3L); // INFY @ 1500
        limitBuy.setSide(OrderSide.BUY);
        limitBuy.setOrderType(OrderType.LIMIT);
        limitBuy.setQuantity(10);
        limitBuy.setRemainingQuantity(10);
        limitBuy.setLimitPrice(new BigDecimal("1400.00"));
        limitBuy.setValidity(OrderValidity.DAY);
        orderService.placeOrder(limitBuy);

        // Remaining available cash = 7,600.00; buying 6 shares @ 1500 = 9,000.00 must be rejected
        assertThrows(InsufficientBalanceException.class, () -> tradingService.buy(3L, 3L, 6));

        // Buying 5 shares @ 1500 = 7,500.00 must succeed
        assertDoesNotThrow(() -> tradingService.buy(3L, 3L, 5));
    }

    @Test
    public void testBracketOrder_ExactReservationAndZeroLeakAfterExit() throws Exception {
        // User 2 places Bracket Buy for 5 RELIANCE shares
        Order bracket = new Order();
        bracket.setUserId(2L);
        bracket.setStockId(1L);
        bracket.setSide(OrderSide.BUY);
        bracket.setOrderType(OrderType.BRACKET);
        bracket.setQuantity(5);
        bracket.setRemainingQuantity(5);
        bracket.setLimitPrice(new BigDecimal("2800.00"));
        bracket.setTargetPrice(new BigDecimal("2900.00"));
        bracket.setStopLossPrice(new BigDecimal("2750.00"));
        bracket.setBracketRole(BracketRole.ENTRY);
        bracket.setValidity(OrderValidity.DAY);

        Order placed = orderService.placeOrder(bracket);

        // Fill entry
        engine.evaluateEligibleOrders(createQuote(1L, "RELIANCE", new BigDecimal("2795.00")));

        // Verify reserved holdings is EXACTLY 5 (not 15 or 10!)
        try (Connection c = DBConnection.getConnection()) {
            int reserved = reservationDAO.getTotalReservedHoldings(c, 2L, 1L);
            assertEquals(5, reserved, "Active OCO bracket must reserve exactly 5 shares, not 2x or 3x");
        }

        // Fill target exit
        engine.evaluateEligibleOrders(createQuote(1L, "RELIANCE", new BigDecimal("2905.00")));

        // Verify reserved holdings drops to 0 (no permanent leak on parent order!)
        try (Connection c = DBConnection.getConnection()) {
            int reservedAfterExit = reservationDAO.getTotalReservedHoldings(c, 2L, 1L);
            assertEquals(0, reservedAfterExit, "Reserved holdings must be 0 after bracket exit completes");

            List<Order> children = orderDAO.findChildOrders(c, placed.getId());
            long filledCount = children.stream().filter(o -> o.getStatus() == OrderStatus.FILLED).count();
            long cancelledCount = children.stream().filter(o -> o.getStatus() == OrderStatus.CANCELLED).count();
            assertEquals(1, filledCount);
            assertEquals(1, cancelledCount);
        }
    }

    @Test
    public void testSellFillFailsSafely_WhenHoldingsMissing() throws Exception {
        // Create an orphan SELL order for User 2 on Stock 1 (User 2 holds 0 RELIANCE)
        Order orphanSell = new Order();
        orphanSell.setUserId(2L);
        orphanSell.setStockId(1L);
        orphanSell.setSide(OrderSide.SELL);
        orphanSell.setOrderType(OrderType.LIMIT);
        orphanSell.setQuantity(5);
        orphanSell.setRemainingQuantity(5);
        orphanSell.setLimitPrice(new BigDecimal("2800.00"));
        orphanSell.setStatus(OrderStatus.OPEN);
        orphanSell.setValidity(OrderValidity.DAY);

        try (Connection c = DBConnection.getConnection()) {
            c.setAutoCommit(false);
            long orderId = orderDAO.insert(c, orphanSell);
            orphanSell.setId(orderId);
            assertThrows(SQLException.class,
                    () -> engine.executeFill(c, orphanSell, new BigDecimal("2800.00"), 5, Instant.now()),
                    "SELL fill without holdings must throw SQLException and never credit unbacked cash");
            c.rollback();
        }
    }
}
