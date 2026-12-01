# SIMTRADE 3.1.1 — Pre-Commit Race Condition & Security Patch Report

**Repository:** `https://github.com/kunal-gswm/simtrade`  
**Branch:** `main`  
**Baseline Commit:** `485acb0` *(all SimTrade 3.1.0 & prior P0/P1 changes preserved in working tree)*  
**Patch Date:** 2026-12-01  
**Commit / Push Status:** **Uncommitted** *(per Section 0 & Section 6 rules)*  

---

## 1. Executive Summary

SimTrade 3.1.1 resolves all remaining **HIGH** (`ORD-CACHE-01`) and **MEDIUM** (`ORD-FEE-01`, `SEC-CACHE-01`) findings identified in `SIMTRADE_3_1_0_PRECOMMIT_REVIEW.md`, and formally documents the accepted `CSP-01` Vaadin Flow 24.3 compatibility exception.

---

## 2. Defects Fixed & Root Causes

### 2.1 [HIGH] `ORD-CACHE-01` — Per-Stock Generation Coordination in `PaperExecutionEngine`
- **Status:** **IMPLEMENTED / TESTED / VERIFIED**
- **File:** `src/main/java/com/project/trading/order/engine/PaperExecutionEngine.java`
- **Root Cause:** `evaluateEligibleOrders` previously checked `activeStockIds`, queried `findActiveByStock`, and removed `stockId` on empty results without coordination. A concurrent `OrderService.placeOrder` calling `markStockActive(stockId)` between the empty query and `activeStockIds.remove(stockId)` could be evicted, causing future ticks to skip the newly placed order. Additionally, `stop()` did not reset cache initialization and `onQuote()` did not check `running.get()`.
- **Implementation:**
  - Replaced `Set<Long> activeStockIds` with `ConcurrentHashMap<Long, StockActiveState>` where `StockActiveState(boolean active, long generation)`.
  - `markStockActive(stockId)` atomically increments `generation` and sets `active = true` via `compute()`.
  - `evaluateEligibleOrders(quote)` captures `observedGen` before querying DB (`queryActiveOrdersForStock`), and on empty results uses `computeIfPresent` to set `active = false` **only if `current.generation() == observedGen`** — never holding a lock across DB queries.
  - `start()` reconstructs active stocks from DB (`findActiveStockIds`) using `markStockActive`; `stop()` clears `stockActiveStates` and sets `activeStockCacheInitialized = false`; `onQuote()` exits immediately when `!running.get()`.

### 2.2 [MEDIUM] `ORD-FEE-01` — `STOP_LOSS_MARKET` BUY Slippage Buffer & Fees
- **Status:** **IMPLEMENTED / TESTED / VERIFIED**
- **File:** `src/main/java/com/project/trading/order/service/OrderService.java`
- **Root Cause:** `OrderService.placeOrder` applied the `1%` slippage buffer only to `OrderType.MARKET` BUY reservations, leaving `STOP_LOSS_MARKET` BUY orders funded at `1.00x * triggerPrice + fees` vulnerable to rollback on `2 bps` adverse fill slippage.
- **Implementation:** Updated `needsSlippageBuffer` to cover both `OrderType.MARKET` and `OrderType.STOP_LOSS_MARKET` BUY orders (`1.01 * estimatedTurnover + estimatedFees`, `BigDecimal` `HALF_UP`), preserving `LIMIT`, `STOP_LOSS_LIMIT`, `TARGET`, and `BRACKET` behavior.

### 2.3 [MEDIUM] `SEC-CACHE-01` — `LoginRateLimiter` Bounded Periodic Eviction & Proxy Guidance
- **Status:** **IMPLEMENTED / TESTED / VERIFIED**
- **Files:** `src/main/java/com/project/trading/util/LoginRateLimiter.java`, `src/main/java/com/project/trading/listener/AppContextListener.java`
- **Root Cause:** Rate-limit `ConcurrentHashMap`s had no periodic eviction of expired entries, risking memory growth under sustained username-spraying attacks.
- **Implementation:**
  - Added `evictExpiredEntries(Instant)` (non-destructive to active counters), a genuine hard cap (`DEFAULT_MAX_TRACKED_KEYS = 10_000`) that evicts expired entries and then oldest entries by `windowStart` when unexpired keys reach capacity, and `startEviction(300)` / `shutdown()` daemon lifecycle wired into `AppContextListener`.
  - **Operational Limitations & Reverse-Proxy Guidance:**
    - Counters are **JVM-local** and reset on application restart.
    - `SecurityService` uses `HttpServletRequest.getRemoteAddr()`; do **not** trust arbitrary client-supplied `X-Forwarded-For` headers. In reverse-proxied deployments, configure Tomcat's `RemoteIpValve` in `server.xml` with explicit `internalProxies` (trusted proxy IPs) so `getRemoteAddr()` resolves safely.

### 2.4 [DOCUMENTED] `CSP-01` — Vaadin Flow 24.3 `'unsafe-eval'` & `'unsafe-inline'` Exception
- **Status:** **VERIFIED (Accepted Limitation)**
- **File:** `src/main/java/com/project/trading/filter/SecurityHeadersFilter.java`
- **Evidence & Trade-off:**
  - Live browser verification (`29f84a5e-76be-4328-956a-bb66895314c0`) proved that removing `'unsafe-eval'` causes Vaadin Flow 24.3 `FlowClient` to stall immediately after `?v-r=init` (leaving `#outlet` blank) because `FlowClient` evaluates dynamic UIDL `loadOnDemand` calls via `new Function(...)`.
  - **Security Trade-off:** `'unsafe-inline'` and `'unsafe-eval'` weaken script-injection defense-in-depth, mitigated by Vaadin's automatic server-side escaping, strict `frame-ancestors 'self'`, `base-uri 'self'`, `form-action 'self'`, and exclusion of wildcard `*` hosts.
  - **Future Migration Path:** Upgrading to Vaadin 24.4+ / 24.5+ with strict nonce/Vite CSP support can remove `'unsafe-eval'`.

---

## 3. Exact Files Changed in 3.1.1

- `src/main/java/com/project/trading/order/engine/PaperExecutionEngine.java`
- `src/main/java/com/project/trading/order/service/OrderService.java`
- `src/main/java/com/project/trading/util/LoginRateLimiter.java`
- `src/main/java/com/project/trading/listener/AppContextListener.java`
- `src/test/java/com/project/trading/order/PaperExecutionEngineTest.java` *(isolated `MarketDataConnectionManager` in `setup()` from ambient simulator quotes left by prior tests)*
- `src/test/java/com/project/trading/order/SimTrade311PatchTest.java` *(6 new deterministic regression tests)*
- `SIMTRADE_3_1_1_PATCH_REPORT.md` *(this report)*

All prior SimTrade 3.1.0 & P0 financial-integrity changes remain intact.

---

## 4. Verification Results

- **Focused Patch Tests (`SimTrade311PatchTest`):** **6 / 6 Passed** (deterministic `CountDownLatch` concurrency test, restart/shutdown safety, `SL-M` BUY buffer & slippage fill, `LoginRateLimiter` eviction, hard-cap enforcement on unexpired entries, & shutdown).
- **Targeted Order Engine Tests (`PaperExecutionEngineTest,SimTrade310OrderEngineTest,SimTrade311PatchTest`):** **17 / 17 Passed** (0 failures, 0 errors, 0 skipped; `BUILD SUCCESS`).
- **Full Regression Suite (`mvn clean test` against `papertrade_test`):** **165 / 165 Passed** (0 failures, 0 errors, 0 skipped; `BUILD SUCCESS` in `01:20 min`).
- **Production Build (`mvn clean package -Pproduction -DskipTests`):** **`BUILD SUCCESS`** in `19.720 s` (`target/paper-trading.war`).

---

## 5. Final Verdict

**SAFE TO COMMIT**
