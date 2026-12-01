# SimTrade Financial Integrity Audit

**Audit Date:** 2026-12-01  
**Scope:** Cash ledger, holdings accounting, order reservations, OCO bracket exits, fees/taxes/slippage, BigDecimal precision.

---

## 1. Monetary Arithmetic & Precision Audit

- **Core Domain & Persistence:** All database monetary columns use `DECIMAL(15,2)` (`users.cash_balance`, `trades.total_amount`, `trades.realized_pnl`, `reserved_funds.reserved_amount`) and `DECIMAL(12,2)` / `DECIMAL(12,4)` (`stocks.price`, `holdings.avg_buy_price`, `fills.fill_price`, `fills.slippage`).
- **Calculation Engine:** `PnLCalculator`, `OrderService`, `PaperExecutionEngine`, `SimulationCostModel`, `BuyOrderExecutor`, and `SellOrderExecutor` perform all monetary math using `BigDecimal` with explicit scale (`2` for currency, `4` for weighted average cost, `6` for intermediate division) and `RoundingMode.HALF_UP`.
- **IEEE-754 Ingestion Boundary:** `DhanPacketParser` receives 32-bit `float` values from DhanHQ binary frames and immediately normalizes via `BigDecimal.valueOf((double) rawPrice).setScale(2, RoundingMode.HALF_UP)`.
- **Display-Only `double` Usage:** `PortfolioService` and `DashboardView`/`PortfolioView` convert `BigDecimal` to `double` solely for percentage progress bar widths and legacy getters (`getNetWorth()`, etc.). No financial ledger mutation uses `double` or `float`.

---

## 2. Cash Ledger & Reservation Audit

### 2.1 Invariants Verified
- **Initial Capital:** `₹100,000.00` (`AppConfig.INITIAL_BALANCE` / `PnLCalculator.STARTING_CAPITAL`).
- **Database Enforcement:** `CONSTRAINT chk_users_cash CHECK (cash_balance >= 0)` prevents negative cash at the MySQL engine level.
- **Available Cash Formula:** `availableCash = users.cash_balance - SUM(reserved_funds WHERE status = 'RESERVED')`.
- **Reservation Lifecycle:**
  - Order placed (`BUY`): `reserved_funds` row inserted as `RESERVED` (`limitPrice * qty` for LIMIT/BRACKET, `1.01 * ltp * qty` for MARKET).
  - Order filled: `users.cash_balance` debited `grossAmount + brokerage + taxes`; `reserved_funds` updated to `COMMITTED`.
  - Order cancelled: `reserved_funds` updated to `RELEASED` (exactly once).

### 2.2 Defects Found & Remediated During This Audit
1. **[P0 FIXED] Double-Spend via `BuyOrderExecutor` (`TradingService.buy`):**
   - *Before:* `BuyOrderExecutor` checked `user.getCashBalance().compareTo(total) < 0`, ignoring `reserved_funds` locked by open `LIMIT`/`BRACKET` orders.
   - *Fix:* `BuyOrderExecutor` now subtracts `reservationDAO.getTotalReservedFunds(c, userId)` before validating cash sufficiency.
2. **[P0 FIXED] Unchecked BUY Fill Cash Debit (`PaperExecutionEngine.executeFill`):**
   - *Before:* `LIMIT` BUY orders reserve `1.00 * limitPrice * qty` (without brokerage/taxes). If a user had exact cash = `limitPrice * qty`, `executeFill` could fail on `chk_users_cash` at the DB layer without an explicit pre-check.
   - *Fix:* Added explicit `if (user.getCashBalance().compareTo(totalDebit) < 0) throw new SQLException(...)` guard before `adjustCash`, guaranteeing atomic rollback. *(Note: Adding a fee buffer to LIMIT BUY reservations remains a P2 enhancement so `OrderServiceTest` exact-turnover expectations are preserved).*

---

## 3. Holdings & OCO Bracket Accounting Audit

### 3.1 Defects Found & Remediated During This Audit
1. **[P0 FIXED] Double-Selling / Unbacked Cash Creation (`SellOrderExecutor` + `PaperExecutionEngine`):**
   - *Reproduction:* A user with 30 shares places a `LIMIT SELL` for 20 shares (reserving 20 in `reserved_holdings`), then calls `PortfolioView` Quick Sell (`TradingService.sell`) for 30 shares. Previously, `SellOrderExecutor` only checked `holdings.quantity >= 30`, deleting all 30 shares. When the `LIMIT SELL` later filled in `PaperExecutionEngine.executeFill`, `if (h != null)` was skipped and cash was credited a second time without deducting any shares!
   - *Fix:*
     - `SellOrderExecutor` now enforces `available = held - reservationDAO.getTotalReservedHoldings(c, userId, stockId)`.
     - `PortfolioView.openSellDialog` now displays and caps quantity at `row.availableQuantity`.
     - `PaperExecutionEngine.executeFill` (SELL branch) now throws `SQLException` if `h == null || h.getQuantity() < fillQty`, making unbacked cash credit impossible.
2. **[P0 FIXED] Bracket Order Triple-Reservation & Permanent Holding Leak (`PaperExecutionEngine.spawnBracketExitOrders`):**
   - *Reproduction:* When a 5-share `BRACKET` BUY filled, `spawnBracketExitOrders` reserved 5 shares on `parent.getId()` (the BUY order!), 5 shares on `targetId`, and 5 shares on `slId` (= 15 shares reserved for 5 held shares). When `TARGET_EXIT` filled, `parent.getId()` remained `RESERVED` permanently (`5` shares leaked forever).
   - *Fix:* Removed the spurious `reserveHoldings(c, parent.getId(), ...)` call, and updated `ReservationDAO.getTotalReservedHoldings` & `getReservedHoldingsMap` to count OCO sibling exit legs (`TARGET_EXIT` + `STOP_LOSS_EXIT` sharing `parent_order_id`) as a single `fillQty` reservation rather than `2x`.

---

## 4. Transaction Costs & Slippage Model

Implemented in `SimulationCostModel.java`:
- **Brokerage:** `min(₹20.00, 0.03% * turnover)` per executed fill.
- **Statutory / Taxes:** `0.00345% * turnover` (flat simplified simulation rate; does not separate STT delivery vs intraday, GST 18% on brokerage, SEBI turnover fee, or stamp duty).
- **Slippage:** `2 bps (0.02%)` applied adversely on `MARKET` and `STOP_LOSS_MARKET` fills (`+2 bps` on BUY, `-2 bps` on SELL).

---

## 5. Accounting Invariants Verification

All invariants are verified by automated tests (`PortfolioAccountingTest`, `FailureAndConcurrencyAuditTest`, `FinancialIntegrityRegressionTest`) against `papertrade_test`:
- Cash never becomes negative (`chk_users_cash` + service guards).
- Holdings never become negative (`chk_holdings_qty` + `SellOrderExecutor` / `PaperExecutionEngine` guards).
- One order cannot execute twice (`FOR UPDATE` row lock + `OrderStatus.isTerminal()` check).
- One OCO bracket cannot execute both exit legs (canonical parent lock + `handleOcoSiblingCancellation`).
- Cancelled orders release reservations exactly once (`WHERE status = 'RESERVED'`).
- Portfolio Net Worth reconciles: `NetWorth == Cash + Sum(Qty * CurrentPrice)`.
