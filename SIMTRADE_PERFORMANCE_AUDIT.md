# SimTrade Performance & Scalability Audit

**Audit Date:** 2026-12-01  
**Scope:** Connection pool benchmarks, SQL query execution plans (`EXPLAIN`), N+1 query remediation, market data throughput, Vaadin Push fan-out, and resource lifecycle.

---

## 1. Database Connection Pool & Query Latency

- **Pool Configuration (`DBConnection.java`):** HikariCP `SimTrade-HikariPool` (`maximumPoolSize = 15`, `minimumIdle = 2`, `connectionTimeout = 10000 ms`, `idleTimeout = 30000 ms`, `maxLifetime = 1800000 ms`, `leakDetectionThreshold = 5000 ms`, server-side prepared statement caching enabled).
- **Measured Benchmark (`ConnectionPoolBenchmarkTest`, 30 iterations):**
  - HikariCP acquisition + query: **10 ms total (0.33 ms/op)**
  - Raw `DriverManager`: **339 ms total (11.30 ms/op)**
  - Measured speedup: **33.90x**.

### 1.1 `EXPLAIN` Plan Verification (`papertrade_test`)
| Query | Index Used | Access Type | Notes |
|---|---|---|---|
| `orders WHERE user_id = ? AND status IN (...) ORDER BY created_at DESC LIMIT 100` | `idx_orders_user_status` | `range` | Uses index condition; filesort on `created_at` (acceptable for <= 100 rows/user). |
| `candles WHERE stock_id = ? AND timeframe = ? ORDER BY open_time DESC LIMIT 120` | `uq_candles_stock_tf_time` | `ref` | Backward index scan; zero filesort. |
| `reserved_funds WHERE user_id = ? AND status = 'RESERVED'` | `idx_res_funds_user_status` | `ref` | Covering index lookup. |
| `trades WHERE user_id = ? ORDER BY executed_at DESC LIMIT 100` | `idx_trades_user_time` | `ref` | Backward index scan; zero filesort. |

### 1.2 N+1 Query Defect Fixed (`PortfolioService`)
- **Defect:** `PortfolioService.buildSummary()` previously opened a new `DBConnection.getConnection()` and executed `ReservationDAO.getTotalReservedHoldings()` inside the `for (Holding h : holdings)` loop (1 connection + 1 query per held stock on every dashboard/portfolio refresh).
- **Fix:** Added `ReservationDAO.getReservedHoldingsMap(Connection c, long userId)` using a single `GROUP BY rh.stock_id` query on the caller's existing connection. Eliminates $N$ connection acquisitions per portfolio load.

---

## 2. Market Data Throughput & Candle Aggregation

- **Candle Persistence (`CandleEngine` + `CandleDAO`):**
  - Active candles are aggregated in-memory in `ConcurrentHashMap<CandleKey, Candle>` across 5 timeframes (`1m`, `5m`, `15m`, `1h`, `1d`) and flushed to MySQL in batches every `10` seconds (`CandleEngine-Flusher`) using `INSERT ... ON DUPLICATE KEY UPDATE`.
  - **Duplicate Daemon Eliminated:** `AppContextListener` previously started `PriceSimulator` (3s tick) unconditionally alongside `SimulatorMarketDataProvider` (3s tick), causing redundant DB batch updates and competing `CandleEngine` ticks. `PriceSimulator` now starts only in `SIMULATED_STREAM` mode, preventing any simulator overhead or interference in `DHAN` live mode.
- **Order Evaluation (`PaperExecutionEngine`):**
  - On each `MarketQuote` tick, queries `orderDAO.findActiveByStock(c, stockId)` and evaluates eligible orders. For 100 instruments ticking every 3s, DB load is ~33 queries/sec, well within HikariCP's 15-connection pool when active orders are sparse.
  - *Scalability Note [P2]:* At high tick rates (e.g., 500+ instruments/sec on live DhanHQ feed), querying `findActiveByStock` on every single tick for stocks with 0 open orders adds unnecessary DB round-trips. Maintaining an in-memory `Set<Long> stockIdsWithActiveOrders` (invalidated on order insert/terminal transition) would eliminate >95% of empty `findActiveByStock` queries.

---

## 3. Vaadin `@Push` Fan-Out & Memory

- **Listener Lifecycle (`MarketDataBroadcaster.java`):**
  - Uses `CopyOnWriteArrayList<BroadcastListener>` and automatically removes detached/closing UIs via `ui.addDetachListener(...)` and `!ui.isAttached() || ui.isClosing()` checks, preventing session memory leaks.
- **Push Frequency:**
  - `MarketView` and `DashboardView` receive `PriceUpdate` (batched map every 3s in simulator mode) and `CandleUpdate` events.
  - *Scalability Note [P2]:* On a live DhanHQ feed with 100+ rapid ticks/sec, broadcasting `CandleUpdate` per tick directly to `ui.access(...)` could saturate Vaadin Push WebSocket frames if not throttled/debounced (e.g., 250ms–500ms UI coalescing).
