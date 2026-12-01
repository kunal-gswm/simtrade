# SimTrade Full Engineering & Production Readiness Audit Report

**Repository:** `https://github.com/kunal-gswm/simtrade`  
**Branch:** `main`  
**Audit Date:** 2026-12-01  
**Application URL:** `http://localhost:8081/paper-trading`  
**Overall Verdict:** **PASS WITH CONDITIONS** *(All confirmed P0 financial integrity bugs found during this audit have been fixed and regression-tested; remaining conditions are P1/P2 hardening items and live DhanHQ credential verification during NSE market hours).*

---

## 1. Executive Summary

An exhaustive engineering, financial, security, database, performance, and UI audit was conducted across the SimTrade codebase (`257` tracked files, `126` main Java classes, `34` test classes).

**Critical Discovery:** Despite previous reports claiming 100% readiness, deep code-path inspection uncovered **three confirmed P0 financial integrity defects** and **two P1/P2 lifecycle/performance defects**:
1. **P0 Double-Selling / Unbacked Cash Creation:** `SellOrderExecutor` (used by `PortfolioView` Quick Sell and legacy `/app/sell`, `/trade`) ignored `reserved_holdings`, and `PaperExecutionEngine.executeFill` silently credited cash on `SELL` even when `holdings` were missing (`h == null`).
2. **P0 Bracket Order Triple-Reservation & Permanent Holding Leak:** `PaperExecutionEngine.spawnBracketExitOrders` reserved shares on `parent.getId()` (the BUY order) in addition to both exit legs (`3x` total), leaving `parent.getId()` permanently `RESERVED` after bracket exit.
3. **P0 Double-Spending Reserved Cash:** `BuyOrderExecutor` ignored `reserved_funds` locked by open `LIMIT`/`BRACKET` orders.
4. **P1 Unconditional `PriceSimulator` in Live Mode:** `AppContextListener` started `PriceSimulator` even when `MARKET_DATA_PROVIDER=DHAN`.
5. **P2 N+1 Connection Leak:** `PortfolioService.buildSummary()` opened a new HikariCP connection per holding inside a loop.

All five defects above were **fixed**, **verified with new regression tests (`FinancialIntegrityRegressionTest`)**, and validated against `papertrade_test`.

---

## 2. Findings Summary by Severity

| Severity | Found | Fixed in Audit | Remaining |
|---|---:|---:|---:|
| **P0 (Critical)** | 3 | 3 | 0 |
| **P1 (High)** | 3 | 1 | 2 (`ORD-01` `updateFillProgress` state check, `ORD-02` fee buffer on LIMIT BUY) |
| **P2 (Medium)** | 8 | 1 | 7 (`ORD-03`, `ORD-04`, `SEC-01`, `SEC-02`, `SEC-03`, `PERF-02`, `OPS-01`) |
| **P3 (Low)** | 2 | 0 | 2 (`SEC-04` GET logout, `SEC-05` historical git `db.properties`) |
| **Total** | **16** | **5** | **11** |

*(Detailed per-finding analysis, reproduction steps, and remediation plans are in [SIMTRADE_REMEDIATION_ROADMAP.md](SIMTRADE_REMEDIATION_ROADMAP.md)).*

---

## 3. Domain Verdicts

| Domain | Verdict | Key Evidence |
|---|---|---|
| **Financial Integrity** | **PASS (after P0 fixes)** | `BigDecimal` arithmetic throughout core ledger; `chk_users_cash` & `chk_holdings_qty` enforced; double-sell, double-spend, and bracket leak fixed & tested (`FinancialIntegrityRegressionTest`). |
| **Order Engine** | **PASS WITH CONDITIONS** | `MARKET`, `LIMIT`, `SL-M`, `SL`, `TARGET`, `BRACKET` (BUY) & OCO mutual exclusion verified; `ORD-01` (`updateFillProgress` transition check) and `ORD-02` (fee buffer on LIMIT reservation) remain open. |
| **Market Data** | **PASS WITH CONDITIONS** | 11-state machine prevents equating HTTP 101 with `LIVE`; simulator vs live provenance clearly separated; live `wss://api-feed.dhan.co` TCP/TLS/101 handshake verified (`215–508 ms`); **authenticated live ticks NOT VERIFIED** (no prod credentials). |
| **Database** | **PASS** | MySQL 8 InnoDB, FKs, CHECK constraints, `FOR UPDATE` row locks, HikariCP (`33.9x` faster than `DriverManager`), `EXPLAIN` confirms index usage on `candles`, `trades`, `reserved_funds`, `orders`. |
| **Security** | **PASS WITH CONDITIONS** | PBKDF2-HMAC-SHA256 (65,536 iter), CSRF tokens, `AuthFilter` + `AuthInitListener` RBAC, `PreparedStatement` everywhere, token redaction verified; historical git `db.properties` exposure (`5b0828ac`) & missing rate-limit/security headers documented. |
| **Performance** | **PASS** | N+1 connection acquisition in `PortfolioService` eliminated; `CandleEngine` batches every 10s; `MarketDataBroadcaster` auto-prunes detached UIs. |
| **Frontend & UI** | **PASS** | Verified live on Tomcat (`http://localhost:8081/paper-trading`) at `1440x900` and `390x844`; Warm Graphite + Copper + Jade theme intact, zero horizontal overflow, explicit `SIMULATION LIVE` / `● SIMULATED DATA STREAM` badges. |

---

## 4. Feature Completeness Inventory

| Feature | Status | Notes |
|---|---|---|
| User Registration, Login, Profile, Password Change | **COMPLETE** | PBKDF2, session fixation protection, profile & password updates. |
| Virtual Portfolio & BigDecimal P&L | **COMPLETE** | Realized/Unrealized P&L, Net Worth, Available vs Reserved cash/holdings. |
| Order Entry (`MARKET`, `LIMIT`, `SL`, `SL-M`, `TARGET`, `BRACKET`) | **COMPLETE** | Full UI & ACID engine; `BRACKET` exit spawning is BUY-entry only. |
| Order Cancellation & OCO Sibling Cancel | **COMPLETE** | Atomic reservation release + canonical parent lock ordering. |
| `DAY` / `IOC` Automatic Order Expiry | **NOT IMPLEMENTED** | `expiry_time` column and enum exist; no scheduled expiry sweeper. |
| Interactive Candlestick Charts (1m–1d, IST 09:15) | **COMPLETE** | Lightweight Charts 4.1.3 + `MarketSessionCalendar` + `CandleEngine`. |
| DhanHQ v2 Live Market Data Adapter | **NOT VERIFIED** | Implemented & tested with fixtures/live handshake; live auth ticks unverified without credentials. |
| Admin Console (Users, Stocks, Trade Monitor, Tools) | **COMPLETE** | Role-gated; `FaultInjector` should be disabled in production. |

---

## 5. Linked Audit Deliverables

1. [SIMTRADE_ARCHITECTURE_MAP.md](../../architecture/SIMTRADE_ARCHITECTURE_MAP.md)
2. [SIMTRADE_FINANCIAL_INTEGRITY_AUDIT.md](SIMTRADE_FINANCIAL_INTEGRITY_AUDIT.md)
3. [SIMTRADE_SECURITY_AUDIT.md](SIMTRADE_SECURITY_AUDIT.md)
4. [SIMTRADE_PERFORMANCE_AUDIT.md](SIMTRADE_PERFORMANCE_AUDIT.md)
5. [SIMTRADE_TEST_COVERAGE_MATRIX.md](SIMTRADE_TEST_COVERAGE_MATRIX.md)
6. [SIMTRADE_REMEDIATION_ROADMAP.md](SIMTRADE_REMEDIATION_ROADMAP.md)
