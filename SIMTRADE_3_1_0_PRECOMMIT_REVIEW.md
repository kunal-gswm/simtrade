# SimTrade 3.1.0 — Independent Pre-Commit Release Review

**Repository:** `https://github.com/kunal-gswm/simtrade`  
**Branch:** `main`  
**Baseline Commit:** `485acb0`  
**Review Date:** 2026-12-01  
**Review Scope:** Complete working-tree diff (26 modified files, 16 untracked files/directories)

---

## 1. Git State & Diff Hygiene Verification

- **Branch & HEAD:** `main` at `485acb0` (cleanly aligned with `origin/main` before working-tree changes).
- **Preserved Prior Fixes:** Confirmed all P0/P1 financial-integrity fixes (`BuyOrderExecutor`, `SellOrderExecutor`, `ReservationDAO` OCO accounting, `PaperExecutionEngine` bracket leak & SELL guard, `PortfolioService` N+1 fix, `AppContextListener` conditional `PriceSimulator`) remain intact.
- **Credentials Check:** Zero real credentials, tokens, or passwords in any modified or untracked file. `.gitignore` ignores `db.properties`.

---

## 2. Verification Results

- **`mvn clean test` (against `papertrade_test`):** **159 / 159 Passed** (0 Failures, 0 Errors, 0 Skipped; 1m 21s).
- **`mvn clean package -Pproduction -DskipTests`:** Verified in this review (see command output).
- **Database Isolation:** Confirmed all automated tests target `papertrade_test` via `DBCreator.main(null)`, never `papertrade`.

---

## 3. Findings by Severity

### [HIGH] `ORD-CACHE-01`: TOCTOU Race Condition in `PaperExecutionEngine.activeStockIds`
- **File & Method:** `src/main/java/com/project/trading/order/engine/PaperExecutionEngine.java` — `evaluateEligibleOrders(MarketQuote)` & `markStockActive(long)`
- **Exact Problem:** `evaluateEligibleOrders` checks `activeStockCacheInitialized && !activeStockIds.contains(stockId)`, queries `orderDAO.findActiveByStock(c, stockId)`, and if empty executes `activeStockIds.remove(stockId)`. There is no synchronization or generation counter between `findActiveByStock` and `activeStockIds.remove(stockId)`.
- **Reproduction Scenario:**
  1. In production (`activeStockCacheInitialized == true`), `stockId = 1` has 0 active orders.
  2. Tick thread calls `evaluateEligibleOrders(quoteForStock1)` (wait: if `activeStockIds` didn't contain `1`, it returns early; suppose `1` *was* in `activeStockIds` from an earlier order that just filled, so tick thread enters `findActiveByStock(c, 1)` which returns `[]`).
  3. Concurrently, `OrderService.placeOrder` inserts a new `LIMIT` order for `stockId = 1`, commits, and calls `executionEngine.markStockActive(1L)` (`activeStockIds.add(1L)`).
  4. Tick thread resumes and executes `activeStockIds.remove(1L)`, evicting `1L` from `activeStockIds`.
- **Potential Impact:** Subsequent market ticks for `stockId = 1` will skip DB evaluation until another order is placed for `stockId = 1` or the server restarts. (Does not corrupt cash/holdings, but can delay/miss fills on the newly placed order.)
- **Recommended Fix:** Replace `Set<Long>` removal with a per-stock `AtomicLong` epoch/version map (`ConcurrentHashMap<Long, AtomicLong>`), or only remove `stockId` inside `activeStockIds.compute(stockId, ...)` when the version observed before `findActiveByStock` still matches the current version. Also reset `activeStockCacheInitialized = false` in `PaperExecutionEngine.stop()` and check `if (!running.get()) return;` in `onQuote`.

---

### [MEDIUM] `ORD-FEE-01`: `STOP_LOSS_MARKET` BUY Orders Lack Slippage Buffer in Cash Reservation
- **File & Method:** `src/main/java/com/project/trading/order/service/OrderService.java` — `placeOrder(Order)`
- **Exact Problem:** `OrderService` adds a `1%` slippage buffer for `OrderType.MARKET` BUY reservations, but uses `1.00x * triggerPrice + fees` for `OrderType.STOP_LOSS_MARKET` BUY orders.
- **Reproduction Scenario:** User places a `STOP_LOSS_MARKET` BUY using 100% of available cash (`triggerPrice * qty + fees`). When triggered, `PaperExecutionEngine` applies `2 bps` adverse slippage (`SimulationCostModel.applySlippage`), making `totalDebit > cash_balance`. `executeFill` safely catches and rolls back, leaving the triggered order stuck in `OPEN`/`TRIGGER_PENDING` rather than filling.
- **Potential Impact:** Order fails to execute at trigger time when funded at 100% cash utilization (no negative balance occurs due to `executeFill` guard).
- **Recommended Fix:** Apply the same `1.01` buffer to `STOP_LOSS_MARKET` BUY reservations in `OrderService.placeOrder`.

---

### [MEDIUM] `SEC-CACHE-01`: `LoginRateLimiter` In-Memory Map & Proxy IP Assumption
- **File & Method:** `src/main/java/com/project/trading/util/LoginRateLimiter.java` & `src/main/java/com/project/trading/ui/security/SecurityService.java`
- **Exact Problem:**
  1. `LoginRateLimiter` stores attempts in unbounded in-memory `ConcurrentHashMap`s (`userIpAttempts`, `ipAttempts`); counters reset on Tomcat restart and expired entries are only evicted on re-access of the same key.
  2. `SecurityService` reads `request.getRemoteAddr()` directly; behind a reverse proxy without Tomcat `RemoteIpValve`, all users share the proxy IP and can hit the 20-attempt IP cap collectively.
- **Potential Impact:** Single-JVM restart clears brute-force counters; reverse-proxied deployments without `RemoteIpValve` may experience shared-IP throttling; sustained username-spraying can grow `userIpAttempts` in memory.
- **Recommended Fix:** Add periodic eviction of expired entries in `LoginRateLimiter`, and configure Tomcat `RemoteIpValve` when deploying behind a reverse proxy.

---

### [MEDIUM] `CSP-01`: `script-src` Includes `'unsafe-inline'` and `'unsafe-eval'`
- **File & Method:** `src/main/java/com/project/trading/filter/SecurityHeadersFilter.java` — `CSP_POLICY`
- **Exact Problem:** `CSP_POLICY` includes `'unsafe-inline' 'unsafe-eval'` in `script-src`.
- **Justification & Practicality of Alternatives:** Empirical browser testing confirmed Vaadin Flow 24.3 `FlowClient` executes dynamic UIDL `loadOnDemand` calls using `new Function(...)`, which fails completely (`#outlet` remains blank) if `'unsafe-eval'` is removed. Eliminating `'unsafe-eval'` is not practical on Vaadin 24.3 without upgrading the framework/architecture. Wildcard `*` hosts remain strictly excluded.

---

### [LOW] `DIFF-01`: Line-Ending (CRLF/LF) Rewrite Noise in 7 Modified Files
- **Files:** `UserService.java`, `BuyOrderExecutor.java`, `SellOrderExecutor.java`, `SecurityService.java`, `market.jsp`, `AdminFeaturesTest.java`, `TradingServiceTest.java`
- **Exact Problem:** Whole-file line-ending conversion increased `git diff --stat` line counts (`+1179/-876`) despite small logical edits.
- **Potential Impact:** No runtime impact; adds noise to code review.
- **Recommended Fix:** Configure `.gitattributes` (`* text=auto`) in a future maintenance commit.

---

## 4. Invariant Checklist Summary

- **Financial Invariants (1–10):** Cash/shares cannot be double-spent or double-sold; reserved funds/shares are enforced across both `OrderService` and `Buy/SellOrderExecutor`; partial fills atomically reduce `reserved_funds`/`reserved_holdings`; cancellation & expiry release reservations cleanly; OCO siblings do not double-reserve; `BigDecimal` used throughout. **PASS.**
- **Order Lifecycle:** `OrderStateMachine` enforced in both `updateStatus` and `updateFillProgress`; `order_events.from_status` recorded accurately; `DAY` expiry uses `MarketSessionCalendar` (`15:30 IST`, restart-safe, idempotent); `IOC` cancels unfilled remainders immediately; `BRACKET` restricted to `BUY` entry. **PASS (with `ORD-CACHE-01` HIGH note above).**
- **Security & Operations:** `POST`-only logout with CSRF, `FaultInjector` disabled by default, `/health` & `/ready` operational with zero secret leaks, security headers active. **PASS.**

---

## 5. Final Pre-Commit Verdict

**SAFE TO COMMIT WITH DOCUMENTED LIMITATIONS**

*(All financial, order-state, and security controls are verified and 159/159 tests pass against `papertrade_test`. The `ORD-CACHE-01` TOCTOU race in `PaperExecutionEngine.activeStockIds` should be fixed in the immediate follow-up patch or before live multi-user production deployment.)*
