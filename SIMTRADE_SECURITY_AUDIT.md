# SimTrade Security Audit

**Audit Date:** 2026-12-01  
**Scope:** Authentication, authorization, web security (CSRF/XSS/SQLi/headers), secret management, Git history, and dependency risk.

---

## 1. Authentication & Password Security

- **Password Hashing (`PasswordUtil.java`):** `PBKDF2WithHmacSHA256`, 65,536 iterations, 256-bit key, 16-byte CSPRNG salt (`SecureRandom`), constant-time verification (`MessageDigest.isEqual`). **Rating: Strong.**
- **Session Fixation Protection (`SessionUtil.java`):** `req.changeSessionId()` is invoked on every login (`SessionUtil.login`). Logout invalidates `HttpSession` and closes `VaadinSession`. **Rating: Strong.**
- **Account Enumeration (`UserService.login`):** Returns identical `"Invalid username or password."` for both unknown usernames and wrong passwords. **Rating: Strong.**
- **Session Timeout (`web.xml`):** Configured to `15` minutes. `JSESSIONID` carries `HttpOnly` flag.
- **Missing Control [P2]:** No login rate limiting / brute-force lockout after repeated failed login attempts.

---

## 2. Authorization & Access Control

- **Servlet Realm (`AuthFilter.java`):** Protects `/app/*`, `/admin/*`, `/legacy/admin/*`, `/dashboard`, `/trade`. Enforces `Role.ADMIN` for admin paths (returns HTTP 403 for ordinary users) and redirects admins away from trader paths.
- **Vaadin Realm (`AuthInitListener.java`):** `BeforeEnterListener` redirects unauthenticated users to `/login` (except `LoginView` and `RegistrationView`), and redirects non-admin users away from `admin/*` routes.
- **IDOR Protection (`OrderService.cancelOrder`):** Explicitly checks `if (order.getUserId() != userId) throw new InvalidOrderException("Unauthorized...")`.
- **Minor Finding [P2]:** `FaultInjector.failMidTrade` is a global static mutable boolean toggleable from `/admin/tools` (`AdminToolsView`) and `/legacy/admin/prices` (`AdminPricesServlet`). If enabled by an admin in production, it causes all `TradingService.buy/sell` transactions to fail and roll back across all users. Should be gated behind a dev/test system property.

---

## 3. Web Security (CSRF, SQLi, XSS, Headers)

- **CSRF (`CsrfFilter.java`):** Synchronizer token (`SecureRandom` 32-byte URL-safe Base64) enforced on mutating HTTP requests (`POST`, `PUT`, `DELETE`) for `/app/*`, `/admin/*`, `/legacy/admin/*`, `/trade`, `/logout`. Vaadin Flow handles native UIDL CSRF tokens internally.
  - *Note [P3]:* `GET /logout` is permitted by `LogoutServlet`, allowing trivial cross-site logout via `<img>` tags.
- **SQL Injection:** Audited all 13 DAO and service classes. Every query uses `PreparedStatement` with bound `?` parameters. Only `DatabaseMigrator` uses `Statement.execute` with static DDL strings. **No SQL injection vulnerabilities found.**
- **XSS:** Vaadin components escape text by default (`Span`, `TextField`, `Grid`). Legacy JSPs use JSTL `<c:out>` / EL escaping.
- **Missing Security Headers [P2]:** No servlet filter sets `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy`, or `Content-Security-Policy` headers on HTTP responses.

---

## 4. Secrets & Git History Audit

- **Current Working Tree (`HEAD`):** No API keys, JWTs, or database passwords are hardcoded in `src/main` or `src/test`. `DBConnection` reads `DB_URL`, `DB_USER`, `DB_PASSWORD` from environment or untracked `db.properties`. `DhanLiveMarketDataProvider` reads `MARKET_DATA_CLIENT_ID`, `MARKET_DATA_ACCESS_TOKEN`, `MARKET_DATA_ENABLED` exclusively from `System.getenv(...)` and redacts tokens/client IDs via `redact()` before logging or setting UI status messages.
- **Historical Git Exposure (Confirmed):**
  - Commit `5b0828ac455f5e2f296d61b12c04b30deaf52990` (2026-10-09) committed `WEB-INF/classes/db.properties` and Tomcat `conf/` files; removed in `a95523d506d85aaad1fc610ace8aaa72fe5d303d`.
  - Commit `e25772761cc3dfda3b58338986592a483075b043` (2026-10-09) committed `src/test/resources/db.properties`; removed in `749ed8c7508358e9b9a6226936ce26c474569bcc`.
  - *Policy:* Git history was **not** rewritten per audit rules; any credentials from those historical commits should be considered rotated/deprecated.
- **Seed Data (`db/seed.sql`):** Contains demo accounts (`admin`, `rahul`, `priya`) with PBKDF2 hashes and documented demo passwords for local testing. Must be replaced/disabled in a real public deployment.

---

## 5. Dependency Security Inventory (`pom.xml`)

| Dependency | Version | Notes |
|---|---|---|
| `com.vaadin:vaadin-core` | `24.3.0` | Current LTS-era Vaadin 24.3; check periodic patch updates (24.3.x / 24.4.x). |
| `com.mysql:mysql-connector-j` | `8.4.0` | Modern MySQL 8.4 LTS connector. |
| `com.zaxxer:HikariCP` | `5.1.0` | Current stable 5.x line. |
| `org.glassfish.web:jakarta.servlet.jsp.jstl` | `3.0.1` | Jakarta EE 10 compatible. |
| `org.junit.jupiter:junit-jupiter` | `5.10.2` | Test scope only. |
