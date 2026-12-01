# SimTrade Architecture Map

**Repository:** `https://github.com/kunal-gswm/simtrade`  
**Branch:** `main`  
**Audit Date:** 2026-12-01  

---

## 1. High-Level System Architecture

SimTrade is a monolithic Java 17 web application packaged as a Jakarta EE 10 WAR (`paper-trading.war`) deployed on Apache Tomcat 10.1.60, backed by MySQL 8 via HikariCP, with a Vaadin Flow 24.3 UI (and TradingView Lightweight Charts 4.1.3 via Vite/Lit) alongside legacy Jakarta Servlets/JSPs.

```
+-------------------------------------------------------------------+
|                        PRESENTATION LAYER                         |
|  Vaadin Flow 24.3 (@Route)          Legacy Servlets (/app/*,      |
|  - DashboardView, MarketView          /legacy/admin/*, /trade)    |
|  - OrdersView, PortfolioView        - BuyServlet, SellServlet     |
|  - HistoryView, ProfileView         - DashboardServlet            |
|  - Admin*View (5 routes)            - LogoutServlet               |
|  - TradingChartView (LightweightCharts 4.1.3)                     |
+-------------------------------------------------------------------+
                 |                                   |
                 v                                   v
+-------------------------------------------------------------------+
|                      SECURITY & FILTER LAYER                      |
|  - EncodingFilter (UTF-8)                                         |
|  - CsrfFilter (Synchronizer token for /app/*, /admin/*, /trade)   |
|  - AuthFilter (Session AuthUser + Role check for servlet paths)   |
|  - AuthInitListener (Vaadin BeforeEnterListener + Role check)     |
+-------------------------------------------------------------------+
                 |                                   |
                 v                                   v
+-------------------------------------------------------------------+
|                     SERVICE & EXECUTION LAYER                     |
|  - OrderService (ACID order placement, reservations, cancel)      |
|  - PaperExecutionEngine (MarketDataListener, OCO, fills, fees)    |
|  - TradingService (Legacy/Quick-Sell via Buy/SellOrderExecutor)   |
|  - PortfolioService & PnLCalculator (BigDecimal accounting)       |
|  - UserService, StockService, CandleService, CandleEngine         |
+-------------------------------------------------------------------+
                 |                                   |
                 v                                   v
+-------------------------------------------------------------------+
|                       MARKET DATA SUBSYSTEM                       |
|  - MarketDataConnectionManager (Singleton active provider router) |
|  - DhanLiveMarketDataProvider (java.net.http.WebSocket v2)        |
|  - DhanPacketParser (Little-Endian binary -> BigDecimal quotes)   |
|  - SimulatorMarketDataProvider (3s random-walk quotes)            |
|  - PriceSimulator (3s batch stock price updater; sim mode only)   |
|  - MarketDataBroadcaster (Thread-safe Vaadin @Push fan-out)       |
+-------------------------------------------------------------------+
                 |
                 v
+-------------------------------------------------------------------+
|                        PERSISTENCE LAYER                          |
|  - DBConnection (HikariCP pool, max 15, leak threshold 5s)        |
|  - MySQL 8.0 (InnoDB, ROW_FORMAT, CHECK & FK constraints)         |
|  - DAOs: UserDAO, StockDAO, HoldingDAO, TradeDAO, CandleDAO,      |
|          OrderDAO, FillDAO, ReservationDAO, StatsDAO              |
+-------------------------------------------------------------------+
```

---

## 2. Package & Component Inventory

| Package | Key Classes | Responsibility |
|---|---|---|
| `com.project.trading.listener` | `AppContextListener` | Initializes `DatabaseMigrator`, `CandleService` async seeding, `CandleEngine`, `PaperExecutionEngine`, and `PriceSimulator` (only in `SIMULATED_STREAM` mode). Cleans up executors, WebSockets, and HikariCP on shutdown. |
| `com.project.trading.filter` | `AuthFilter`, `CsrfFilter`, `EncodingFilter` | Servlet-level authentication, role enforcement, CSRF synchronizer tokens, UTF-8 encoding. |
| `com.project.trading.ui.security` | `AuthInitListener`, `SecurityService` | Vaadin `BeforeEnterListener` route guard, `HttpSession` + `VaadinSession` login/logout. |
| `com.project.trading.ui.views` | `MainLayout`, `LoginView`, `RegistrationView`, `DashboardView`, `MarketView`, `OrdersView`, `PortfolioView`, `HistoryView`, `ProfileView` | Trader terminal UI views, order entry dialogs, live feed status badges, `@Push` subscriptions. |
| `com.project.trading.ui.admin` | `AdminLayout`, `AdminDashboardView`, `AdminStocksView`, `AdminUsersView`, `AdminTradeMonitorView`, `AdminToolsView` | Admin console, user blocking, stock CRUD, global trade monitor, simulator/fault-injector controls. |
| `com.project.trading.order.service` | `OrderService`, `OrderStateMachine`, `SimulationCostModel` | Order validation, risk limits, cash/holding reservations, state transitions, brokerage/taxes/slippage. |
| `com.project.trading.order.engine` | `PaperExecutionEngine` | Evaluates active `OPEN`/`TRIGGER_PENDING` orders on `MarketQuote` ticks; executes fills, OCO bracket exits, and broadcasts trades. |
| `com.project.trading.order.dao` | `OrderDAO`, `FillDAO`, `ReservationDAO` | JDBC persistence with `SELECT ... FOR UPDATE` row locking on orders and reservations. |
| `com.project.trading.service` | `TradingService`, `PortfolioService`, `PnLCalculator`, `UserService`, `StockService`, `CandleService`, `CandleEngine` | Legacy/quick trade execution, portfolio aggregation, BigDecimal P&L, OHLCV aggregation & persistence. |
| `com.project.trading.marketdata.*` | `MarketDataConnectionManager`, `DhanLiveMarketDataProvider`, `DhanPacketParser`, `SimulatorMarketDataProvider`, `InstrumentMappingService`, `MarketDataHealthService` | Provider-neutral market data routing, DhanHQ v2 WebSocket client, binary packet decoding, 11-state lifecycle, staleness monitoring. |
| `com.project.trading.dao` | `UserDAO`, `StockDAO`, `HoldingDAO`, `TradeDAO`, `CandleDAO`, `StatsDAO` | Core JDBC DAOs using `PreparedStatement` and `FOR UPDATE` where required. |
| `com.project.trading.util` | `DBConnection`, `DatabaseMigrator`, `PasswordUtil`, `SessionUtil`, `Validator`, `FaultInjector`, `AppConfig` | HikariCP pool, PBKDF2-HMAC-SHA256 hashing, session fixation protection, input validation. |

---

## 3. Critical Execution Flows

### 3.1 Advanced Order Placement & Execution (`OrderService` -> `PaperExecutionEngine`)
1. **UI Entry (`MarketView`)**: User selects Buy/Sell, Order Type (`MARKET`, `LIMIT`, `STOP_LOSS_MARKET`, `STOP_LOSS_LIMIT`, `TARGET`, `BRACKET`), Quantity, Validity.
2. **Validation & Guardrails (`OrderService.placeOrder`)**:
   - Validates quantity (`1..10000`), price positivity, and open order limit (`50` active orders/user).
   - For `MARKET` orders, checks `MarketQuote != null`, `!isStale()`, and `feedStatus.isOrderSubmissionAllowed()`.
3. **ACID Reservation Transaction**:
   - Locks `users` row (`FOR UPDATE`).
   - **BUY**: Computes `availableCash = cash_balance - SUM(reserved_funds)`; inserts `orders` row + `reserved_funds` (`RESERVED`).
   - **SELL**: Locks `holdings` row (`FOR UPDATE`); computes `availableQty = held - SUM(reserved_holdings)` (OCO-aware); inserts `orders` row + `reserved_holdings` (`RESERVED`).
   - Commits transaction.
4. **Immediate / Tick Evaluation (`PaperExecutionEngine`)**:
   - Evaluates eligible orders on `MarketQuote` events.
   - Locks parent order first (if bracket child), then target order (`FOR UPDATE`), then `users` (`FOR UPDATE`), then `holdings` (`FOR UPDATE`).
   - Records `fills`, adjusts `users.cash_balance`, updates/deletes `holdings`, inserts `trades`, commits `reserved_funds` / `reserved_holdings`, and cancels OCO sibling exits.
   - Broadcasts `TradeUpdate` via `MarketDataBroadcaster`.

### 3.2 Live Market Data Ingestion (`DhanLiveMarketDataProvider`)
1. `MarketDataConnectionManager` checks `MARKET_DATA_PROVIDER`. If `DHAN`, instantiates `DhanLiveMarketDataProvider` (otherwise `SimulatorMarketDataProvider`).
2. `DhanLiveMarketDataProvider.connect()` verifies `MARKET_DATA_CLIENT_ID`, `MARKET_DATA_ACCESS_TOKEN`, and `MARKET_DATA_ENABLED=true`. If missing, remains `NOT_CONFIGURED`.
3. When configured, connects to `wss://api-feed.dhan.co?version=2&token=...&clientId=...&authType=2`.
4. Transitions: `CONNECTING` -> `WEBSOCKET_CONNECTED` (HTTP 101) -> `AUTHENTICATING` -> `AUTHENTICATED` -> `SUBSCRIBING` -> `LIVE` (only upon receipt of first valid binary quote packet).
5. `DhanPacketParser` decodes Little-Endian IEEE-754 floats to `BigDecimal` (scale 2, `HALF_UP`), drops out-of-order packets, and dispatches to `CandleEngine` + `PaperExecutionEngine`.

---

## 4. Data Ownership & Concurrency Model

- **Source of Truth:** MySQL 8 (`papertrade` in runtime, `papertrade_test` in tests). No HTTP session or in-memory map holds authoritative cash, holdings, or order balances.
- **Locking Hierarchy:** To prevent deadlocks, transactions acquire locks in canonical order: `parent_order` -> `order` -> `user` -> `holding` -> `reservation`.
- **Background Daemons:**
  - `CandleEngine-Flusher` (10s interval)
  - `SimulatorMarketDataProvider-Daemon` (3s interval, simulator mode)
  - `PriceSimulator-Daemon` (3s interval, simulator mode only)
  - `DhanHealthMonitor-Daemon` (5s interval, live mode)
  - `DhanReconnect-Daemon` (exponential backoff, live mode)
