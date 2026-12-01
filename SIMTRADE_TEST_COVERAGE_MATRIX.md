# SimTrade Test Coverage Matrix

**Audit Date:** 2026-12-01  
**Test Database:** `papertrade_test` (isolated from `papertrade` via `DBCreator`)  
**Total Tests Executed:** 147 (0 Failures, 0 Errors, 0 Skipped)

---

## 1. Feature-to-Test Mapping

| Domain / Feature | Test Class(es) | Type | Status |
|---|---|---|---|
| **Password Hashing & Verification** | `PasswordUtilTest` | Unit | Covered |
| **CSRF Synchronizer Token Filter** | `CsrfFilterTest` (5) | Unit (Mocked Servlet) | Covered |
| **Admin Route Security** | `AdminSecurityTest` (1) | Unit | Covered |
| **User Registration, Login, Profile** | `UserServiceTest` (8) | Integration (`papertrade_test`) | Covered |
| **Direct Buy/Sell & Concurrency** | `TradingServiceTest` (8) | Integration (`papertrade_test`) | Covered |
| **Order Placement, Reservations, Cancel** | `OrderServiceTest` (7) | Integration (`papertrade_test`) | Covered |
| **Order State Machine Transitions** | `OrderStateMachineTest` (7) | Unit | Covered |
| **Paper Execution Engine (MKT/LMT/SL/SL-M/OCO)** | `PaperExecutionEngineTest` (16+) | Integration (`papertrade_test`) | Covered |
| **Portfolio Accounting & BigDecimal P&L** | `PortfolioAccountingTest`, `PnLCalculatorTest` (18), `FinancialPrecisionTest` | Unit + Integration | Covered |
| **P0/P1 Double-Sell, Double-Spend, Bracket Leak** | `FinancialIntegrityRegressionTest` (4) | Integration (`papertrade_test`) | **Added & Verified** |
| **Concurrency, OCO Mutual Exclusion, Recovery** | `FailureAndConcurrencyAuditTest` (9) | Integration (`papertrade_test`) | Covered |
| **DhanHQ Binary Packet Parser (Code 2/4/8/50)** | `DhanPacketParserTest` (4) | Unit (Fixtures) | Covered |
| **DhanHQ Activation & Order Stale Blocking** | `DhanLiveMarketDataActivationTest` (7) | Integration (`papertrade_test`) | Covered |
| **DhanHQ Live Handshake & E2E Flow** | `DhanLiveFeedEndToEndValidationTest` (8) | Integration + Live Network | Covered (Auth `NOT VERIFIED` without prod token) |
| **11-State Machine & Secret Redaction** | `DhanAuthenticationStateMachineTest` (10) | Integration + Test Double | Covered |
| **NSE Market Session Calendar & Holidays** | `MarketSessionCalendarTest` (7) | Unit | Covered |
| **Timeframe Alignment (IST 09:15 Anchor)** | `TimeframeTest` (6) | Unit | Covered |
| **Candle Engine, DAO, Benchmark & Recovery** | `CandleEngineTest` (6), `CandleDAOTest` (2), `CandleReconciliationTest`, `CandleRestartRecoveryTest`, `CandleBenchmarkTest` | Integration (`papertrade_test`) | Covered |
| **Vaadin Broadcaster & Views** | `MarketDataBroadcasterTest` (4), `DashboardViewTest` (1), `DashboardDataTest`, `ServletDataConsistencyTest` | Unit + Integration | Covered |
| **HikariCP Pool Benchmark** | `ConnectionPoolBenchmarkTest` (1) | Integration (`papertrade_test`) | Covered |

---

## 2. Unit vs. Integration Distinction

- **Pure Unit Tests:** `PasswordUtilTest`, `CsrfFilterTest`, `OrderStateMachineTest`, `PnLCalculatorTest`, `DhanPacketParserTest`, `MarketSessionCalendarTest`, `TimeframeTest`, `MarketDataBroadcasterTest`, `AdminSecurityTest`, `DashboardViewTest`.
- **Database Integration Tests (`papertrade_test`):** All `*ServiceTest`, `OrderServiceTest`, `PaperExecutionEngineTest`, `PortfolioAccountingTest`, `FailureAndConcurrencyAuditTest`, `FinancialIntegrityRegressionTest`, `Candle*Test`, `Dhan*Test` (using `DBCreator.main(null)` to reset `papertrade_test` per test).
- **Live Network Tests:** `DhanLiveFeedEndToEndValidationTest.test02_ActualWebSocketEndpointHandshake` connects to `wss://api-feed.dhan.co` and verifies TLS 1.3 + HTTP 101 upgrade (`~215-508 ms`) followed by gateway close `1006` for unprovisioned tokens. Authenticated live tick streaming remains `NOT VERIFIED` due to absent production credentials.

---

## 3. Identified Coverage Gaps

1. **Automated End-to-End Vaadin UI Integration Tests (TestBench/Playwright):** UI layout and flows are verified via live browser subagent rather than Maven-phase headless browser tests.
2. **Order Expiry (`DAY` / `IOC` / `GTC`) Scheduler:** `orders.expiry_time` exists in schema, and `OrderValidity` enum exists, but automated end-of-day expiry sweep execution is not implemented or tested.
3. **Partial Fill Multi-Tranche Execution:** `PaperExecutionEngine` supports `filled_quantity`/`remaining_quantity`, but simulated fills currently execute 100% of `remaining_quantity` in a single fill.
