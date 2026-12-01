# SIMTRADE 3.1.0 RELEASE AUDIT

**Repository:** `https://github.com/kunal-gswm/simtrade`  
**Branch:** `main`  
**Baseline HEAD Commit:** `485acb0` (with preserved P0/P1 audit fixes in working tree)  
**Release Date:** 2026-12-01  
**Trading Mode:** **PAPER TRADING ONLY** *(Zero real broker order execution, zero real money, zero payment gateways)*

---

## 1. Executive Summary

SimTrade 3.1.0 completes the Order Engine Completeness & Security Hardening milestone, resolving all remaining P1 order-engine findings (`ORD-01`, `ORD-02`) and P2/P3 operational & security hardening items (`ORD-03`, `ORD-04`, `SEC-01`, `SEC-02`, `SEC-03`, `SEC-04`, `SEC-05`, `OPS-01`), while preserving all P0 financial-integrity fixes from the full audit.

---

## 2. Finding-by-Finding Implementation & Verification Status

| ID | Finding | Status | Summary of Implementation |
|---|---|---|---|
| **FIN-01..04, PERF-01** | Preserved P0/P1/P2 Audit Fixes | **IMPLEMENTED / TESTED / VERIFIED** | Double-sell guard (`SellOrderExecutor`, `PortfolioView`, `PaperExecutionEngine`), bracket triple-reservation fix (`ReservationDAO`, `PaperExecutionEngine`), double-spend guard (`BuyOrderExecutor`), `PortfolioService` N+1 elimination, conditional `PriceSimulator` startup (`AppContextListener`). |
| **ORD-01** | Enforce `OrderStateMachine` everywhere & fix `order_events` | **IMPLEMENTED / TESTED / VERIFIED** | `OrderDAO.updateFillProgress` now locks the row (`FOR UPDATE`), calls `OrderStateMachine.validateTransition(current.getStatus(), status, orderId)`, and records actual `from_status` in `order_events`. `PaperExecutionEngine` `SL-M` trigger now transitions `TRIGGER_PENDING -> OPEN -> FILLED` via `orderDAO.updateStatus`. |
| **ORD-02** | Fix `LIMIT` BUY Fee Reservations & Partial Fill Recalculation | **IMPLEMENTED / TESTED / VERIFIED** | `OrderService` reserves `estimatedTurnover + SimulationCostModel.calculateTotalFees(estimatedTurnover)` (+1% buffer for `MARKET`). Partial fills reduce `reserved_funds.reserved_amount` / `reserved_holdings.reserved_quantity` atomically via `ReservationDAO.adjustReserved*ForPartialFill`. |
| **ORD-03** | Restrict `BRACKET` Entry Orders to `BUY` | **IMPLEMENTED / TESTED / VERIFIED** | `OrderService.validateOrder` rejects `BRACKET` with `side != BUY` (`InvalidOrderException`). `MarketView` disables `BRACKET` when `SELL` is toggled. |
| **ORD-04** | `DAY` and `IOC` Order Expiry | **IMPLEMENTED / TESTED / VERIFIED** | `OrderService.calculateDayExpiry` anchors `DAY` orders to NSE `15:30:00 IST` using `MarketSessionCalendar` (weekends/holidays aware). `OrderExpiryService` daemon expires due `DAY` orders idempotently with `FOR UPDATE` locks and releases reservations. `IOC` orders immediately evaluate and cancel any unfilled remainder. |
| **SEC-01** | Login Rate Limiting | **IMPLEMENTED / TESTED / VERIFIED** | `LoginRateLimiter` tracks `(username, clientIp)` (default 5/15min) and `clientIp` (default 20/15min) with automatic window decay (no permanent DoS lockout). Integrated into `UserService.login` and `SecurityService`. |
| **SEC-02** | HTTP Security Headers & CSP | **IMPLEMENTED / TESTED / VERIFIED** | `SecurityHeadersFilter` (`/*`) sets `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy: strict-origin-when-cross-origin`, `Cache-Control: no-store` on authenticated paths, and Vaadin 24.3-compatible `Content-Security-Policy` (without wildcard `*` hosts). |
| **SEC-03** | Disable `FaultInjector` in Production | **IMPLEMENTED / TESTED / VERIFIED** | `FaultInjector` defaults to disabled (`simtrade.faultInjector.enabled=false`). `AdminPricesServlet` returns HTTP 403 and `AdminToolsView` disables/blocks toggling in production. |
| **OPS-01** | `/health` and `/ready` Endpoints | **IMPLEMENTED / TESTED / VERIFIED** | `HealthServlet` (`/health` -> `200 {"status":"UP"}`) and `ReadinessServlet` (`/ready` -> `200`/`503` using `Connection.isValid(2)` with zero credential/URL/error exposure). |
| **SEC-04** | Change `GET /logout` to `POST` | **IMPLEMENTED / TESTED / VERIFIED** | `LogoutServlet.doGet` returns `405 Method Not Allowed` without invalidating session. `prices.jsp`, `stocks.jsp`, `market.jsp`, `stock-detail.jsp` updated to `POST` forms with `${csrfToken}`. |
| **SEC-05** | Historical Credential Exposure | **VERIFIED** | `.gitignore` ignores `db.properties`. Zero secrets in `HEAD` source, tests, or logs. Historical commits `5b0828ac` and `e2577276` remain documented for credential rotation without rewriting Git history. |
| **PERF-02** | `PaperExecutionEngine` Active Stock Index | **IMPLEMENTED / TESTED** | `PaperExecutionEngine` maintains `activeStockIds` (`ConcurrentHashMap.newKeySet()`) initialized from DB on `start()` and updated on `placeOrder` to skip `findActiveByStock` queries for stocks with 0 active orders. |

---

## 3. Files Modified & Created (SimTrade 3.1.0)

### New Source Files
- `src/main/java/com/project/trading/order/service/OrderExpiryService.java`
- `src/main/java/com/project/trading/util/LoginRateLimiter.java`
- `src/main/java/com/project/trading/filter/SecurityHeadersFilter.java`
- `src/main/java/com/project/trading/servlet/HealthServlet.java`
- `src/main/java/com/project/trading/servlet/ReadinessServlet.java`

### Modified Source Files (including preserved 3.0.4/Audit fixes)
- `src/main/java/com/project/trading/listener/AppContextListener.java`
- `src/main/java/com/project/trading/order/dao/OrderDAO.java`
- `src/main/java/com/project/trading/order/dao/ReservationDAO.java`
- `src/main/java/com/project/trading/order/engine/PaperExecutionEngine.java`
- `src/main/java/com/project/trading/order/service/OrderService.java`
- `src/main/java/com/project/trading/service/PortfolioService.java`
- `src/main/java/com/project/trading/service/UserService.java`
- `src/main/java/com/project/trading/service/order/BuyOrderExecutor.java`
- `src/main/java/com/project/trading/service/order/SellOrderExecutor.java`
- `src/main/java/com/project/trading/servlet/AdminPricesServlet.java`
- `src/main/java/com/project/trading/servlet/LogoutServlet.java`
- `src/main/java/com/project/trading/ui/admin/AdminToolsView.java`
- `src/main/java/com/project/trading/ui/security/SecurityService.java`
- `src/main/java/com/project/trading/ui/views/LoginView.java`
- `src/main/java/com/project/trading/ui/views/MarketView.java`
- `src/main/java/com/project/trading/ui/views/PortfolioView.java`
- `src/main/java/com/project/trading/util/FaultInjector.java`
- `src/main/webapp/WEB-INF/jsp/admin/prices.jsp`
- `src/main/webapp/WEB-INF/jsp/admin/stocks.jsp`
- `src/main/webapp/WEB-INF/jsp/market.jsp`
- `src/main/webapp/WEB-INF/jsp/stock-detail.jsp`

### New & Updated Test Files
- `src/test/java/com/project/trading/order/FinancialIntegrityRegressionTest.java` (4 tests)
- `src/test/java/com/project/trading/order/SimTrade310OrderEngineTest.java` (6 tests)
- `src/test/java/com/project/trading/security/SimTrade310SecurityAndOpsTest.java` (6 tests)
- `src/test/java/com/project/trading/order/OrderServiceTest.java` (updated fee reservation expectation)
- `src/test/java/com/project/trading/order/PortfolioAccountingTest.java` (updated fee reservation expectation)

---

## 4. CSP Exceptions & Operational Notes

- **CSP (`SecurityHeadersFilter.CSP_POLICY`):**
  - `'unsafe-inline'` and `'unsafe-eval'` are required in `script-src` because Vaadin Flow 24.3 `FlowClient` executes dynamic UIDL `loadOnDemand` calls via `new Function(...)` and injects inline bootstrap scripts.
  - `'unsafe-inline'` and `https://fonts.googleapis.com` are required in `style-src` for Lumo component styles and Google Fonts stylesheets (`Inter` / `JetBrains Mono`).
  - `https://fonts.gstatic.com` is required in `font-src` for Google Fonts `.woff2` files.
  - `ws: wss:` is required in `connect-src` for Vaadin `@Push` Atmosphere WebSocket transport.
  - Wildcard `*` origins are strictly omitted.
- **Database Changes:** No schema DDL changes required (`orders.expiry_time`, `order_events.from_status`, `reserved_funds`, and `reserved_holdings` already exist in `db/schema.sql`).
- **Transaction Cost Model Limitation:** `SimulationCostModel` uses a simplified flat `0.03%` (max ₹20) brokerage + `0.00345%` statutory rate; it does not differentiate delivery vs intraday STT, 18% GST on brokerage, or state-specific stamp duty.

---

## 5. Paper-Trading-Only Confirmation

SimTrade 3.1.0 executes all orders strictly inside the internal `PaperExecutionEngine` against MySQL virtual balances (`papertrade` / `papertrade_test`). No real broker order APIs, real-money transfers, or payment gateways exist in the codebase.
