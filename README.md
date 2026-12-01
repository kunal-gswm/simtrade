<p align="center">
  <img src="docs/assets/brand/simtrade-logo.svg" alt="SimTrade" width="380" />
</p>

<h1 align="center">SimTrade 3.1.1</h1>

<p align="center">
  <strong>Java-Based Paper Trading &amp; Order Execution Simulator for Indian Equities</strong>
</p>

<p align="center">
  <img alt="Java 17" src="https://img.shields.io/badge/Java-17-1B1D23?style=flat-square&logo=openjdk&logoColor=D98A56" />
  <img alt="Vaadin 24.3" src="https://img.shields.io/badge/Vaadin-24.3-1B1D23?style=flat-square&logo=vaadin&logoColor=D98A56" />
  <img alt="MySQL 8.0+" src="https://img.shields.io/badge/MySQL-8.0+-1B1D23?style=flat-square&logo=mysql&logoColor=34D399" />
  <img alt="Tomcat 10.1" src="https://img.shields.io/badge/Tomcat-10.1-1B1D23?style=flat-square&logo=apachetomcat&logoColor=D98A56" />
  <img alt="Maven 3.8+" src="https://img.shields.io/badge/Maven-3.8+-1B1D23?style=flat-square&logo=apachemaven&logoColor=34D399" />
  <img alt="JUnit 5" src="https://img.shields.io/badge/Tests-165%20Passing-1B1D23?style=flat-square&logo=junit5&logoColor=34D399" />
</p>

<p align="center">
  <strong>SimTrade 3.1.1</strong> · Paper Trading · Market Simulation · Order Execution
</p>

---

SimTrade is a paper-trading platform built on **Java 17**, **Vaadin Flow 24.3**, **Jakarta Servlet 6 / JSP 3.0**, **HikariCP**, and **MySQL 8**. Users start with a virtual cash balance of ₹1,00,000, inspect live simulated NSE equity quotes and OHLCV candlestick charts, submit paper orders (`MARKET`, `LIMIT`, `STOP_LOSS_MARKET`, `STOP_LOSS_LIMIT`, `TARGET`, and `BRACKET` with OCO exits), and track cash reservations, holdings, and realized/unrealized P&L in real time.

> **Paper-Trading Only:** SimTrade never places real broker orders or processes real money. An optional read-only DhanHQ v2 WebSocket market-data adapter is implemented, but authenticated production DhanHQ live feed delivery remains **NOT VERIFIED** in this environment.

<p align="center">
  <img src="docs/assets/screenshots/dashboard-desktop.png" alt="SimTrade Overview Dashboard (1440x900)" width="860" />
  <br />
  <em>SimTrade 3.1.1 Overview Dashboard (1440x900) — Warm Graphite, Copper &amp; Jade terminal with live simulated market status, portfolio KPIs, capital allocation, and TradingView Lightweight Charts.</em>
</p>

---

## Feature Overview

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/illustrations/market-data.svg" width="56" alt="Market Data" /><br />
      <strong>Market Data &amp; Candles</strong><br />
      <sub>Simulated NSE tick stream, DhanHQ v2 WebSocket adapter (read-only), quote freshness &amp; stale-data guardrails, market-data provenance, and NSE session-aware OHLCV candles (<code>1m</code>, <code>5m</code>, <code>15m</code>, <code>1h</code>, <code>1d</code>).</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/illustrations/trade-execution.svg" width="56" alt="Paper Trading Engine" /><br />
      <strong>Paper Trading Engine</strong><br />
      <sub><code>MARKET</code>, <code>LIMIT</code>, <code>STOP_LOSS_MARKET</code>, <code>STOP_LOSS_LIMIT</code>, <code>TARGET</code>, and BUY-entry <code>BRACKET</code> orders with OCO exits, <code>DAY</code>/<code>IOC</code> validity, reservation accounting, and state-machine validation.</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/illustrations/portfolio-management.svg" width="56" alt="Portfolio Management" /><br />
      <strong>Portfolio &amp; Accounting</strong><br />
      <sub><code>BigDecimal</code> precision for available cash, reserved funds, holdings and reserved quantities, mark-to-market valuation, realized/unrealized P&amp;L, and full order/trade history.</sub>
    </td>
    <td align="center" width="25%">
      <strong>Security &amp; Operations</strong><br />
      <sub>PBKDF2-HMAC-SHA256 hashing, CSRF tokens, session-fixation protection, RBAC, bounded <code>LoginRateLimiter</code>, HTTP security headers/CSP, POST-only logout, production <code>FaultInjector</code> lock, and <code>/health</code> &amp; <code>/ready</code> probes.</sub>
    </td>
  </tr>
</table>

---

## Application Screenshots

### Desktop Views (`1440x900`)

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/market-desktop.png" alt="Market Quotes Desktop" width="100%" /><br />
      <sub><strong>Market Quotes:</strong> Live simulated NSE quote table with Bid/Ask, LTP, 24h change, sector filter, and symbol search.</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/stock-detail-desktop.png" alt="Stock Detail & Candlestick Chart Desktop" width="100%" /><br />
      <sub><strong>Stock Chart &amp; Timeframes:</strong> Selected symbol (<code>RELIANCE</code>) with TradingView Lightweight Charts OHLCV candles and <code>1m</code>/<code>5m</code>/<code>15m</code>/<code>1h</code>/<code>1d</code> selector.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/order-entry-desktop.png" alt="Order Entry Modal Desktop" width="100%" /><br />
      <sub><strong>Order Entry:</strong> <code>BUY</code>/<code>SELL</code> modal supporting <code>Market</code>, <code>Limit</code>, <code>SL-M</code>, <code>SL</code>, <code>Target</code>, and <code>Bracket</code> orders with estimated order value.</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/portfolio-desktop.png" alt="Portfolio & Holdings Desktop" width="100%" /><br />
      <sub><strong>Portfolio &amp; Holdings:</strong> Available cash, total invested, mark-to-market holdings value, capital allocation bar, and realized/unrealized P&amp;L.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" colspan="2">
      <img src="docs/assets/screenshots/order-history-desktop.png" alt="Order Book & Executions Desktop" width="75%" /><br />
      <sub><strong>Order Book &amp; Executions:</strong> Active/pending counts, locked margin (reserved funds), order status filters, and execution fill history.</sub>
    </td>
  </tr>
</table>

### Responsive Mobile Views (`390x844`)

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/dashboard-mobile.png" alt="Mobile Dashboard (390x844)" width="260" /><br />
      <sub><strong>Mobile Dashboard:</strong> Compact navigation drawer, 2-column KPI grid, and responsive candlestick chart.</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/screenshots/market-mobile.png" alt="Mobile Market Quotes (390x844)" width="260" /><br />
      <sub><strong>Mobile Market Quotes:</strong> Responsive search, sector filter, simulated stream badge, and chart controls.</sub>
    </td>
  </tr>
</table>

---

## Architecture Overview

SimTrade follows a layered Java web architecture.

<p align="center">
  <img src="docs/assets/illustrations/architecture.svg" alt="SimTrade 3.1.1 System Architecture" width="840" />
</p>

| Layer | Responsibility | Key Components |
|---|---|---|
| **Vaadin Flow UI** | Reactive trading terminal at `/ui/*` | `DashboardView`, `MarketView`, `OrdersView`, `PortfolioView`, `HistoryView`, `SettingsView`, `AdminToolsView` |
| **Servlet / JSP UI** | Server-rendered web interface & operational probes | `DashboardServlet`, `MarketServlet`, `LogoutServlet`, `HealthServlet` (`/health`), `ReadinessServlet` (`/ready`) |
| **Paper Execution & Services** | ACID order placement, reservations, matching, expiry | `OrderService`, `PaperExecutionEngine`, `OrderExpiryService`, `PortfolioService`, `TradingService`, `SimulationCostModel` |
| **Market Data & Candles** | Quote ingestion, 11-state connection machine, OHLCV aggregation | `MarketDataConnectionManager`, `SimulatorMarketDataProvider`, `DhanLiveMarketDataProvider`, `CandleEngine`, `MarketDataBroadcaster` |
| **Persistence (DAO + MySQL)** | JDBC prepared statements, row-level locking, InnoDB schema | `OrderDAO`, `ReservationDAO`, `FillDAO`, `CandleDAO`, `UserDAO`, `StockDAO`, `HoldingDAO`, `TradeDAO`, `HikariCP` |

---

## Technology Stack

| Category | Technology | Version |
|---|---|---|
| Language | Java (JDK) | 17 |
| Modern UI | Vaadin Flow | 24.3.0 |
| Charting | TradingView Lightweight Charts | 4.1.3 |
| Legacy UI & Probes | Jakarta Servlet / JSP / JSTL | 6.0.0 / 3.0.x |
| Connection Pool | HikariCP | 5.1.0 |
| Database | MySQL (InnoDB) | 8.0+ |
| JDBC Driver | MySQL Connector/J | 8.4.0 |
| Build Tool | Apache Maven | 3.9+ |
| Application Server | Apache Tomcat | 10.1 |
| Charting | TradingView Lightweight Charts | 4.1.3 |
| Market Data | DhanHQ v2 WebSocket adapter / Simulator | Optional |
| Testing | JUnit Jupiter | 5.10.2 |

---

## Installation & Setup

### Prerequisites
- **JDK 17+**
- **MySQL 8.0+**
- **Apache Maven 3.8+**
- **Apache Tomcat 10.1+**

### 1. Clone & Initialize Database

> **Warning:** `db/schema.sql` starts with `DROP DATABASE IF EXISTS papertrade`. Back up any existing database before running it.

```bash
git clone https://github.com/kunal-gswm/simtrade.git
cd simtrade
mysql -u root -p < db/schema.sql
mysql -u root -p papertrade < db/seed.sql
```

### 2. Configure Database Connection

Create `src/main/resources/db.properties` (git-ignored) or supply `DB_URL`, `DB_USER`, and `DB_PASSWORD` environment variables:

```properties
db.url=jdbc:mysql://localhost:3306/papertrade?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Kolkata
db.user=root
db.password=YOUR_PASSWORD
```

For isolated automated tests, create `src/test/resources/db.properties` pointing to `papertrade_test`.

### 3. Build & Deploy

```bash
mvn clean package -Pproduction -DskipTests
cp target/paper-trading.war $CATALINA_HOME/webapps/
```

Start Tomcat and open `http://localhost:8080/paper-trading` (or your configured Tomcat HTTP port).

---

## Market-Data Configuration

By default, `MarketDataConnectionManager` runs `SimulatorMarketDataProvider` (`PriceSimulator`) so the platform works out of the box with clearly labeled `PAPER SIMULATION` / `SIMULATED DATA STREAM` provenance.

To enable the optional read-only DhanHQ v2 WebSocket adapter, configure environment variables:

- `DHAN_CLIENT_ID` — DhanHQ client identifier
- `DHAN_ACCESS_TOKEN` — DhanHQ access token

`MarketDataConnectionManager` enforces a strict 11-state connection machine (`NOT_CONFIGURED` through `LIVE` and `STALE`), secret redaction in logs/status messages, and stale-quote order rejection. **Authenticated production DhanHQ market-data delivery remains NOT VERIFIED** in this environment because live broker credentials are not provisioned here.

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

Run the full automated JUnit 5 suite against `papertrade_test`:

```bash
mvn clean test
```

- **Latest verified run (SimTrade 3.1.1):** **165 / 165 tests passing** (0 failures, 0 errors, 0 skipped).
- Covers order state-machine transitions (`OrderStateMachine`), reservation accounting, `DAY`/`IOC` expiry, `BRACKET` OCO exits, `PaperExecutionEngine` active-stock cache concurrency, `STOP_LOSS_MARKET` slippage buffers, `CandleEngine` aggregation, `LoginRateLimiter` eviction & hard cap, CSRF/security headers, and `HikariCP` connection pooling.

---

## Security & Operations

- **Password Hashing:** `PBKDF2WithHmacSHA256` (65,536 iterations, 256-bit key, 16-byte random salt).
- **CSRF & Session Protection:** Synchronizer token validation (`CsrfFilter`), `HttpSession` ID regeneration on login, and POST-only `/logout`.
- **RBAC & Rate Limiting:** Server-side `AuthFilter` separating `USER` and `ADMIN` routes, plus `LoginRateLimiter` with periodic expiration eviction and a strict 10,000-key hard cap.
- **HTTP Security Headers:** `SecurityHeadersFilter` applies `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, and Content-Security-Policy headers.
- **Operational Guardrails:** `FaultInjector` is disabled by default in production (`simtrade.fault.enabled`), and `/health` and `/ready` servlets expose liveness and DB readiness checks.

---

## Known Limitations

- **DhanHQ Live Feed:** Authenticated live DhanHQ WebSocket market-data delivery is **NOT VERIFIED** without provisioned credentials.
- **Cost Model:** `SimulationCostModel` uses a simplified brokerage/tax/slippage model for educational paper trading.
- **Vaadin CSP Exception (`CSP-01`):** `SecurityHeadersFilter` retains `'unsafe-inline'` and `'unsafe-eval'` in `script-src` for Vaadin Flow 24.3 `FlowClient` compatibility.
- **JVM-Local Rate Limiting (`SEC-CACHE-01`):** `LoginRateLimiter` counters are JVM-local; reverse-proxied deployments should configure Tomcat's `RemoteIpValve` with explicit `internalProxies`.

---

## Project Structure

```text
simtrade/
├── db/                         # MySQL DDL (schema.sql) and demo seed data (seed.sql)
├── docs/
│   ├── README.md               # Documentation index
│   ├── architecture/           # System architecture map
│   ├── assets/                 # Brand logo, 1440x900 & 390x844 screenshots, SVG diagrams
│   ├── audits/                 # Engineering, financial, security & performance audits
│   └── releases/               # Chronological release audits & patch reports
├── src/
│   ├── main/java/com/project/trading/   # Market data, order engine, services, DAOs, UI & servlets
│   ├── main/resources/                  # Application resources & db.properties.example
│   ├── main/webapp/                     # JSP views & web.xml
│   └── test/java/com/project/trading/   # JUnit 5 test suite (165 tests)
└── pom.xml                     # Maven & Vaadin production build configuration
```

The directory listing is representative. Consult the repository for the complete current package structure.

---

## Documentation & Release History

- **Documentation Index:** [docs/README.md](docs/README.md)
- **Architecture Map:** [docs/architecture/SIMTRADE_ARCHITECTURE_MAP.md](docs/architecture/SIMTRADE_ARCHITECTURE_MAP.md)
- **Latest Release (3.1.1):** [SimTrade 3.1.1 Patch Report](docs/releases/3.1/SIMTRADE_3_1_1_PATCH_REPORT.md)
- **Historical Releases:** [docs/releases/README.md](docs/releases/README.md)
- **Latest Audit (2026-12-01):** [Full Engineering & Production Readiness Audit](docs/audits/2026-12-01/SIMTRADE_FULL_AUDIT_REPORT.md)

| Version | Highlights | Report |
|---|---|---|
| **3.1.1** | Active-stock cache race fix (`ORD-CACHE-01`), `SL-M` BUY slippage buffer (`ORD-FEE-01`), `LoginRateLimiter` hard cap & eviction (`SEC-CACHE-01`) | [3.1.1 Patch Report](docs/releases/3.1/SIMTRADE_3_1_1_PATCH_REPORT.md) |
| **3.1.0** | `OrderStateMachine` enforcement, atomic reservations, `DAY`/`IOC` expiry, `SecurityHeadersFilter`, `/health` & `/ready` | [3.1.0 Release Audit](docs/releases/3.1/SIMTRADE_3_1_0_RELEASE_AUDIT.md) |
| **3.0.x** | 11-state market-data machine, DhanHQ v2 WebSocket adapter, `CandleEngine`, stale-quote guardrails | [3.0.4 Validation](docs/releases/3.0/SIMTRADE_3_0_4_AUTHENTICATION_VALIDATION.md) |
| **2.0** | Dual Vaadin Flow / Servlet-JSP architecture, HikariCP + MySQL, PBKDF2 & CSRF | [2.0 Architecture](docs/architecture.md) |

---

## Disclaimer & License

SimTrade is an educational paper-trading simulator. It does not execute real broker orders, process real money, or provide investment advice. No license file has been specified for this repository; all rights are reserved by the author unless otherwise stated.
