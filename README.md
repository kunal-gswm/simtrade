<p align="center">
  <img src="docs/assets/simtrade-logo.svg" alt="SimTrade" width="400" />
</p>

<p align="center">
  <strong>A Java-Based Stock Market Paper Trading Platform</strong>
</p>

<p align="center">
  <img alt="Java 17" src="https://img.shields.io/badge/Java-17-0F172A?style=flat-square&logo=openjdk&logoColor=white" />
  <img alt="Maven 3.9+" src="https://img.shields.io/badge/Maven-3.9+-4F46E5?style=flat-square&logo=apachemaven&logoColor=white" />
  <img alt="Vaadin 24" src="https://img.shields.io/badge/Vaadin-24.3-2563EB?style=flat-square&logo=vaadin&logoColor=white" />
  <img alt="MySQL 8" src="https://img.shields.io/badge/MySQL-8.0+-16A34A?style=flat-square&logo=mysql&logoColor=white" />
  <img alt="Tomcat 10" src="https://img.shields.io/badge/Tomcat-10.1-F59E0B?style=flat-square&logo=apachetomcat&logoColor=white" />
</p>

<p align="center">
  <strong>SimTrade 3.1.1</strong> · Paper Trading · Market Simulation · Order Execution
</p>

---

## Overview

SimTrade is an educational stock-market paper-trading platform designed to simulate trading operations in a controlled environment.

Users receive a virtual cash balance, monitor stock prices, place paper orders, manage holdings, and evaluate portfolio performance without risking real money.

Built using Java 17, Vaadin Flow, MySQL and Apache Tomcat, SimTrade combines a modern web interface with a persistent order-execution engine and market-data infrastructure.

The platform supports simulated market data and includes an optional DhanHQ v2 WebSocket integration for market-data ingestion. Its trading engine remains strictly paper-only: it does not execute real broker orders or handle real money.

**Current release: 3.1.1**

## Dashboard Preview

<p align="center">
  <img src="docs/assets/simtrade-dashboard.svg" alt="SimTrade Dashboard Preview" width="800" />
  <br />
  <em>Illustrative dashboard preview. Market values shown may be simulated.</em>
</p>

---

## Features

### 1. Market Data & Charting

- Background market-price simulation.
- DhanHQ v2 WebSocket market-data adapter.
- Market-data connection and subscription management.
- Quote freshness and stale-data protection.
- Persistent OHLCV candle storage.
- Multiple chart timeframes: 1m, 5m, 15m, 1h and 1d.
- NSE trading-session-aware candle boundaries.
- TradingView Lightweight Charts integration.
- Historical candle backfilling and provenance tracking.

**Important:** The DhanHQ integration has been implemented and its WebSocket transport has been tested. Authenticated production market-data delivery remains unverified because valid production credentials have not been provisioned.

### 2. Paper Order Execution

- MARKET orders.
- LIMIT orders.
- STOP_LOSS_MARKET orders.
- STOP_LOSS_LIMIT orders.
- TARGET orders.
- BRACKET orders with OCO exit handling.
- DAY and IOC time-in-force support.
- Partial-fill reservation accounting.
- Order lifecycle validation.
- Persistent order history and event records.
- Cancellation and expiry handling.
- Protection against double-spending cash and selling reserved holdings.

### 3. Portfolio Management

- Persistent cash balance.
- Holdings and available quantity tracking.
- Reserved funds and reserved holdings.
- Current portfolio valuation.
- Realized and unrealized P&L.
- Transaction history.
- Portfolio accounting reconciliation.

All financial calculations use Java `BigDecimal` to avoid floating-point precision errors.

### 4. Security & Access Control

- PBKDF2-HMAC-SHA256 password hashing.
- Session fixation protection.
- CSRF protection.
- Role-based access control.
- Server-side authorization checks.
- Login rate limiting.
- HTTP security headers and Content Security Policy.
- POST-only logout.
- Production restrictions for development fault-injection tools.
- Prepared statements for database access.

### 5. Operational Reliability

- MySQL-backed persistent trading state.
- HikariCP connection pooling.
- Transactional order execution.
- Row-level locking for critical financial operations.
- Automated DAY-order expiry.
- Application health endpoint.
- Database readiness endpoint.
- Regression tests for financial and concurrency invariants.

---

## Architecture

SimTrade follows a layered Java web architecture.

<p align="center">
  <img src="docs/assets/architecture.svg" alt="SimTrade Architecture" width="750" />
</p>

### Core components

| Component | Responsibility |
|---|---|
| Vaadin UI | Interactive dashboard, market, portfolio and order interfaces |
| Servlet/JSP | Legacy server-rendered web interface |
| Service Layer | Business rules, order validation and portfolio operations |
| Order Engine | Paper order evaluation, execution and lifecycle management |
| Market Data Layer | Quote ingestion, provider connections and market simulation |
| Candle Engine | OHLCV generation and historical candle management |
| DAO Layer | JDBC-based persistent data access |
| Database | MySQL-backed trading state, orders, reservations and market data |

### Important services

| Service | Responsibility |
|---|---|
| `PaperExecutionEngine` | Evaluates eligible orders and processes paper fills |
| `OrderService` | Validates and places orders |
| `OrderExpiryService` | Handles DAY-order expiry |
| `MarketDataConnectionManager` | Manages market-data provider connections |
| `CandleEngine` | Generates and maintains OHLCV candles |
| `PortfolioService` | Calculates portfolio positions and reservations |
| `LoginRateLimiter` | Controls repeated authentication attempts |

For the detailed architecture and component relationships, see the [Architecture Map](docs/architecture/SIMTRADE_ARCHITECTURE_MAP.md).

---

## Technology Stack

| Category | Technology | Version |
|---|---|---|
| Language | Java | 17 |
| Modern UI | Vaadin Flow | 24.3 |
| Legacy UI | Jakarta Servlet, JSP, JSTL | Servlet 6 / JSTL 3 |
| Database | MySQL | 8.0+ |
| Connection Pool | HikariCP | 5.1.0 |
| JDBC Driver | MySQL Connector/J | 8.4.0 |
| Build Tool | Apache Maven | 3.9+ |
| Application Server | Apache Tomcat | 10.1 |
| Charting | TradingView Lightweight Charts | 4.1.3 |
| Market Data | DhanHQ v2 WebSocket adapter / Simulator | Optional |
| Testing | JUnit Jupiter | 5.10.2 |

---

## Getting Started

### Prerequisites

- JDK 17 or later
- MySQL 8.0+
- Apache Maven 3.9+
- Apache Tomcat 10.1+

### 1. Clone the repository

```bash
git clone https://github.com/kunal-gswm/simtrade.git
cd simtrade
```

### 2. Create the database

**Warning:** Inspect `db/schema.sql` before executing it. The schema script may drop and recreate the `papertrade` database. Back up existing data first.

```bash
mysql -u root -p < db/schema.sql
mysql -u root -p papertrade < db/seed.sql
```

### 3. Configure database credentials

Create:

`src/main/resources/db.properties`

```properties
db.url=jdbc:mysql://localhost:3306/papertrade
db.user=root
db.password=YOUR_PASSWORD
```

For automated tests, configure a separate database:

`src/test/resources/db.properties`

```properties
db.url=jdbc:mysql://localhost:3306/papertrade_test
db.user=root
db.password=YOUR_PASSWORD
```

Never commit actual credentials or local database configuration files.

### 4. Build the application

Development build:

```bash
mvn clean package
```

Production build:

```bash
mvn clean package -Pproduction -DskipTests
```

The WAR artifact is generated at:

```text
target/paper-trading.war
```

### 5. Deploy to Tomcat

Copy the WAR file into Tomcat's `webapps` directory:

```bash
cp target/paper-trading.war $CATALINA_HOME/webapps/
```

Start Tomcat and access:

```text
http://localhost:8080/paper-trading
```

The exact port and context path depend on your Tomcat configuration.

---

## Market Data Configuration

SimTrade supports a simulated market-data mode and includes a DhanHQ v2 WebSocket integration.

### Simulation mode

The simulator generates market prices for paper-trading and development workflows.

### DhanHQ integration

The DhanHQ adapter supports the WebSocket connection and market-data packet processing workflow.

To use authenticated provider data:

- Obtain valid DhanHQ credentials through the provider.
- Configure credentials using the application's supported external configuration mechanism.
- Never hardcode credentials or commit them to Git.
- Verify authentication and subscription success.
- Confirm actual incoming provider ticks before treating the feed as live.

**Current verification status:** Authenticated production DhanHQ market-data delivery is not yet verified.

SimTrade does not send orders to DhanHQ or any other broker.

---

## Testing

Run the automated test suite:

```bash
mvn clean test
```

The latest reported regression run for SimTrade 3.1.1:

| Metric | Result |
|---|---:|
| Tests executed | 165 |
| Passed | 165 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

Tests use the isolated `papertrade_test` database rather than the development `papertrade` database.

### Important test areas

- Financial precision and accounting invariants.
- Buy and sell execution.
- Reserved cash and holdings.
- Bracket OCO reservation behavior.
- Order-state transitions.
- DAY and IOC expiry.
- Concurrent order execution.
- Market-data and candle processing.
- Authentication and authorization.
- CSRF protection.
- Login rate limiting.
- Health and readiness endpoints.

Test counts reflect the latest reported run and may change as the project evolves.

---

## Security

SimTrade includes several application-level security controls:

| Area | Implementation |
|---|---|
| Password storage | PBKDF2-HMAC-SHA256 |
| Session management | Session ID regeneration |
| CSRF | Token-based protection |
| Authorization | Server-side role checks |
| Database access | Prepared statements |
| Authentication | Login rate limiting |
| HTTP protection | Security headers and CSP |
| Logout | POST with CSRF protection |
| Development tools | Fault injection disabled by default in production |

### Known security limitations

- Login rate-limit counters are JVM-local and reset after application restart.
- The current Vaadin Flow 24.3 setup requires documented CSP exceptions, including `unsafe-eval` and `unsafe-inline`.
- Reverse-proxy deployments require appropriate trusted-proxy configuration.

See the [Security Audit](docs/audits/2026-12-01/SIMTRADE_SECURITY_AUDIT.md) for more details.

---

## Financial Model & Limitations

SimTrade uses a simplified transaction-cost model for paper execution.

The current model does not fully reproduce every real-world Indian market charge, including all segment-specific brokerage, STT, GST, SEBI charges and stamp duty.

Paper execution prices and simulated market behavior should not be interpreted as guaranteed real-world execution prices.

The application is an educational simulator, not a brokerage platform or investment-advisory service.

---

## Project Structure

```text
simtrade/
├── db/
│   ├── schema.sql
│   └── seed.sql
│
├── docs/
│   ├── architecture/
│   ├── audits/
│   ├── releases/
│   ├── assets/
│   └── README.md
│
├── src/
│   ├── main/
│   │   ├── java/com/project/trading/
│   │   │   ├── dao/
│   │   │   ├── exception/
│   │   │   ├── filter/
│   │   │   ├── listener/
│   │   │   ├── model/
│   │   │   ├── service/
│   │   │   ├── servlet/
│   │   │   ├── simulator/
│   │   │   ├── ui/
│   │   │   ├── util/
│   │   │   └── web/
│   │   ├── resources/
│   │   └── webapp/
│   │
│   └── test/
│       ├── java/
│       └── resources/
│
├── pom.xml
├── README.md
└── .gitignore
```

The directory listing is representative. Consult the repository for the complete current package structure.

---

## Documentation

Project documentation is organized by purpose.

- **[Documentation Index](docs/README.md)** — Main documentation navigation.
- **[Architecture Map](docs/architecture/SIMTRADE_ARCHITECTURE_MAP.md)** — System components and architecture.
- **[Architecture Documentation](docs/architecture.md)** — Earlier architecture reference.
- **[Release History](docs/releases/README.md)** — Chronological release documentation.
- **[SimTrade 3.1.1 Patch Report](docs/releases/3.1/SIMTRADE_3_1_1_PATCH_REPORT.md)** — Latest order-engine and security patch.
- **[Full Engineering Audit](docs/audits/2026-12-01/SIMTRADE_FULL_AUDIT_REPORT.md)** — System-wide audit.
- **[Financial Integrity Audit](docs/audits/2026-12-01/SIMTRADE_FINANCIAL_INTEGRITY_AUDIT.md)** — Financial correctness findings.

---

## Release History

| Version | Major Changes |
|---|---|
| 3.0 | Market-data infrastructure and paper execution |
| 3.0.1 | Order-engine and OCO concurrency hardening |
| 3.0.2 | DhanHQ v2 WebSocket adapter |
| 3.0.3 | Live-feed transport validation |
| 3.0.4 | Explicit market-data authentication state machine |
| 3.1.0 | Order lifecycle, financial-integrity and security hardening |
| 3.1.1 | Active-stock cache race fix, reservation correction and rate-limit eviction |

See the [Release Index](docs/releases/README.md) for detailed reports.

---

## Disclaimer

SimTrade is an educational paper-trading and market-simulation application.

- It does not execute real-money trades.
- It does not provide investment advice.
- It does not guarantee that simulated fills match real exchange execution.
- Its optional market-data integration does not imply broker order-execution capability.

Use the platform for software engineering, market simulation and trading-system experimentation.

---

## License

No license file has been specified for this repository. All rights are reserved by the author unless otherwise stated.
