# SimTrade Release History

Chronological index of SimTrade releases, audits, and validation reports.

## SimTrade 3.1.x — Order Engine & Security Hardening
- **3.1.1** — [SimTrade 3.1.1 Patch Report](3.1/SIMTRADE_3_1_1_PATCH_REPORT.md): Fixes `ORD-CACHE-01` active-stock cache race, `ORD-FEE-01` `STOP_LOSS_MARKET` BUY slippage buffer, and `SEC-CACHE-01` `LoginRateLimiter` bounded eviction with hard cap.
- **3.1.0** — [SimTrade 3.1.0 Release Audit](3.1/SIMTRADE_3_1_0_RELEASE_AUDIT.md) | [Pre-Commit Review](3.1/SIMTRADE_3_1_0_PRECOMMIT_REVIEW.md): Enforces `OrderStateMachine`, atomic reservations, DAY/IOC order expiry, security headers/CSP, and health/readiness endpoints.

## SimTrade 3.0.x — Live Market Data Integration & Validation
- **3.0.4** — [Authentication & Genuine Live Feed Validation](3.0/SIMTRADE_3_0_4_AUTHENTICATION_VALIDATION.md): Explicit 11-state connection machine, secret redaction, and stale-quote order guardrails *(authenticated DhanHQ live connectivity remains NOT VERIFIED without credentials)*.
- **3.0.3** — [Live Feed End-to-End Validation](3.0/SIMTRADE_3_0_3_LIVE_FEED_VALIDATION.md): End-to-end validation suite for quote ingestion, `CandleEngine`, and stale-feed rejection.
- **3.0.2** — [Live Market Data Activation Report](3.0/SIMTRADE_3_0_2_LIVE_FEED_REPORT.md): DhanHQ v2 WebSocket client, binary packet parser, and instrument mapping.
- **3.0.1** — [Production Readiness Audit](3.0/SIMTRADE_3_0_1_AUDIT.md): Baseline audit and bracket OCO concurrency hardening.
- **3.0.0** — [Implementation Report](3.0/SIMTRADE_3_0_IMPLEMENTATION_REPORT.md): Initial SimTrade 3.0 paper-trading order engine and market-data architecture.

## SimTrade 2.0 — Foundation & Dual UI
- [SimTrade 2.0 Audit](../SIMTRADE_2_AUDIT.md) | [SimTrade 2.0 Roadmap](../SIMTRADE_2_ROADMAP.md)
