# SimTrade Remediation Roadmap

**Audit Date:** 2026-12-01  
**Baseline Commit:** `485acb0` (plus P0/P1 audit fixes in current working tree)

---

## 1. Summary of Findings & Remediation Status

| ID | Severity | Area | Finding | Status |
|---|---|---|---|---|
| **FIN-01** | **P0** | Financial Integrity | `SellOrderExecutor` ignored `reserved_holdings` and `PaperExecutionEngine` silently credited cash on SELL even when `holding == null`, enabling double-selling. | **FIXED** (with regression test) |
| **FIN-02** | **P0** | Financial Integrity | `PaperExecutionEngine.spawnBracketExitOrders` reserved holdings on `parent.getId()` (BUY order) and never released it, permanently leaking reserved shares (`3x` reservation). | **FIXED** (with regression test) |
| **FIN-03** | **P0** | Financial Integrity | `BuyOrderExecutor` ignored `reserved_funds`, allowing double-spending of cash locked in open `LIMIT` orders. | **FIXED** (with regression test) |
| **FIN-04** | **P1** | Execution Engine | `PaperExecutionEngine.executeFill` (BUY) lacked an explicit pre-debit cash balance check before `adjustCash`. | **FIXED** |
| **MKT-01** | **P1** | Market Data / Lifecycle | `AppContextListener` started `PriceSimulator` unconditionally even when `MARKET_DATA_PROVIDER=DHAN`, risking simulator ticks polluting live mode. | **FIXED** |
| **PERF-01** | **P2** | Performance | `PortfolioService.buildSummary()` opened a new DB connection per holding inside a loop (N+1 queries). | **FIXED** (`getReservedHoldingsMap`) |
| **ORD-01** | **P1** | Order Engine | `OrderDAO.updateFillProgress` does not invoke `OrderStateMachine.validateTransition` and logs `from_status = null` in `order_events`. | **OPEN** (Recommended next fix) |
| **ORD-02** | **P1** | Order Engine | `OrderService` does not add simulated brokerage/taxes buffer to `LIMIT` BUY `reserved_funds`; an account with exact `limitPrice * qty` cash will fail at fill time. | **OPEN** (Recommended next fix) |
| **ORD-03** | **P2** | Order Engine | `BRACKET` SELL entry orders do not spawn child `TARGET`/`SL` BUY exit legs (`spawnBracketExitOrders` is only in `BUY` branch). | **OPEN** |
| **ORD-04** | **P2** | Order Engine | `DAY` / `IOC` order expiry scheduler (`expiry_time`) is not implemented. | **OPEN** |
| **SEC-01** | **P2** | Security | Missing login rate-limiting / brute-force lockout in `UserService.login`. | **OPEN** |
| **SEC-02** | **P2** | Security | Missing HTTP security headers filter (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`). | **OPEN** |
| **SEC-03** | **P2** | Security / Ops | `FaultInjector.failMidTrade` is accessible in production UI (`/admin/tools`). Should be gated behind `-Dsimtrade.faultInjector.enabled=true`. | **OPEN** |
| **SEC-04** | **P3** | Security | `GET /logout` allows CSRF-triggered logout. | **OPEN** |
| **SEC-05** | **P3** | Git History | Historical commits `5b0828ac` and `e2577276` (2026-10-09) contained `db.properties` (removed from HEAD). Rotate any old local/dev credentials if reused. | **DOCUMENTED** |
| **PERF-02** | **P2** | Scalability | `PaperExecutionEngine.evaluateEligibleOrders` queries `findActiveByStock` on every tick even when 0 orders exist for that stock; add in-memory active-stock index. | **OPEN** |
| **OPS-01** | **P2** | Operations | No `/health` or `/ready` JSON healthcheck endpoint for Tomcat/load-balancer monitoring. | **OPEN** |

---

## 2. Suggested Version Milestones

### Milestone 3.1.0 — Order Engine Completeness & Security Hardening
1. Enforce `OrderStateMachine.validateTransition` inside `OrderDAO.updateFillProgress`.
2. Reserve `estimatedTurnover + estimatedFees` on `LIMIT`/`BRACKET` BUY orders (updating `OrderServiceTest` assertions accordingly).
3. Support `BRACKET` short/SELL entry exit legs or explicitly restrict `BRACKET` to `BUY` in `validateOrder`.
4. Implement `DAY` / `IOC` order expiry sweep job and `SecurityHeadersFilter` + login rate limiter.
5. Gate `FaultInjector` behind explicit dev/test flag and add `/health` endpoint.

### Milestone 3.1.1 — Live DhanHQ Production Verification
1. Provision valid DhanHQ credentials (`MARKET_DATA_CLIENT_ID`, `MARKET_DATA_ACCESS_TOKEN`, `MARKET_DATA_ENABLED=true`) during NSE trading hours (09:15–15:30 IST).
2. Capture live `RELIANCE`, `TCS`, `INFY` binary packets, verify `LIVE` state transition, `CandleSource.LIVE_PROVIDER` chart updates, and benchmark 100+ instrument tick throughput with UI push throttling.
