package com.project.trading.security;

import com.project.trading.DBCreator;
import com.project.trading.exception.AuthenticationException;
import com.project.trading.filter.SecurityHeadersFilter;
import com.project.trading.service.UserService;
import com.project.trading.servlet.HealthServlet;
import com.project.trading.servlet.LogoutServlet;
import com.project.trading.servlet.ReadinessServlet;
import com.project.trading.util.FaultInjector;
import com.project.trading.util.LoginRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SimTrade 3.1.0 Security & Operational Endpoints Tests:
 * - SEC-01: LoginRateLimiter & generic auth failures
 * - SEC-02: SecurityHeadersFilter (CSP, X-Frame-Options, X-Content-Type-Options, Cache-Control)
 * - SEC-03: FaultInjector disabled in production mode by default
 * - SEC-04: LogoutServlet rejects GET (405) and requires POST
 * - OPS-01: /health and /ready endpoints
 */
public class SimTrade310SecurityAndOpsTest {

    @BeforeEach
    public void setup() throws Exception {
        DBCreator.main(null);
        LoginRateLimiter.getInstance().clearAll();
        System.clearProperty("simtrade.faultInjector.enabled");
        FaultInjector.failMidTrade = false;
    }

    @AfterEach
    public void teardown() {
        LoginRateLimiter.getInstance().clearAll();
        System.clearProperty("simtrade.faultInjector.enabled");
        FaultInjector.failMidTrade = false;
    }

    @Test
    public void testSEC01_LoginRateLimiterThresholdDecayAndReset() {
        LoginRateLimiter limiter = new LoginRateLimiter(3, 10, 60);
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

        assertFalse(limiter.isBlocked("rahul", "10.0.0.1", t0));
        limiter.recordFailure("rahul", "10.0.0.1", t0);
        limiter.recordFailure("rahul", "10.0.0.1", t0.plusSeconds(1));
        assertFalse(limiter.isBlocked("rahul", "10.0.0.1", t0.plusSeconds(2)));

        // 3rd failure blocks (rahul, 10.0.0.1)
        limiter.recordFailure("rahul", "10.0.0.1", t0.plusSeconds(3));
        assertTrue(limiter.isBlocked("rahul", "10.0.0.1", t0.plusSeconds(4)));
        // Different IP is not locked out (prevents attacker DoS locking victim globally)
        assertFalse(limiter.isBlocked("rahul", "10.0.0.2", t0.plusSeconds(4)));

        // Window decays after 60s
        assertFalse(limiter.isBlocked("rahul", "10.0.0.1", t0.plusSeconds(65)));

        // Success resets counter
        limiter.recordFailure("priya", "10.0.0.3", t0);
        limiter.recordFailure("priya", "10.0.0.3", t0);
        limiter.recordSuccess("priya", "10.0.0.3");
        limiter.recordFailure("priya", "10.0.0.3", t0);
        assertFalse(limiter.isBlocked("priya", "10.0.0.3", t0));
    }

    @Test
    public void testSEC01_UserServiceEnforcesRateLimitWithGenericMessage() {
        UserService userService = new UserService();
        for (int i = 0; i < 5; i++) {
            AuthenticationException ex = assertThrows(AuthenticationException.class,
                    () -> userService.login("nonexistent_user", "wrong", "192.168.1.50"));
            assertEquals("Invalid username or password.", ex.getMessage());
        }
        AuthenticationException blockedEx = assertThrows(AuthenticationException.class,
                () -> userService.login("nonexistent_user", "wrong", "192.168.1.50"));
        assertTrue(blockedEx.getMessage().contains("Too many failed login attempts"));
    }

    @Test
    public void testSEC02_SecurityHeadersFilterAppliesCompatibleHeaders() throws Exception {
        SecurityHeadersFilter filter = new SecurityHeadersFilter();
        Map<String, String> headers = new HashMap<>();

        HttpServletRequest req = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> "getRequestURI".equals(method.getName()) ? "/paper-trading/ui/dashboard" : null);

        HttpServletResponse resp = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (proxy, method, args) -> {
                    if ("setHeader".equals(method.getName())) {
                        headers.put((String) args[0], (String) args[1]);
                    }
                    return null;
                });

        AtomicBoolean chained = new AtomicBoolean(false);
        FilterChain chain = (r, s) -> chained.set(true);

        filter.doFilter(req, resp, chain);

        assertTrue(chained.get());
        assertEquals("nosniff", headers.get("X-Content-Type-Options"));
        assertEquals("SAMEORIGIN", headers.get("X-Frame-Options"));
        assertEquals("strict-origin-when-cross-origin", headers.get("Referrer-Policy"));
        assertNotNull(headers.get("Content-Security-Policy"));
        assertFalse(headers.get("Content-Security-Policy").contains("*"));
        assertTrue(headers.get("Content-Security-Policy").contains("frame-ancestors 'self'"));
        assertTrue(headers.get("Cache-Control").contains("no-store"));
    }

    @Test
    public void testSEC03_FaultInjectorDisabledByDefaultAndEnabledInDevMode() {
        assertFalse(FaultInjector.isEnabled());
        assertThrows(IllegalStateException.class, () -> FaultInjector.setFailMidTrade(true));

        // Even if someone flips field directly, checkpoint is a no-op when disabled
        FaultInjector.failMidTrade = true;
        assertDoesNotThrow(() -> FaultInjector.checkpoint("test"));

        // Enable explicitly for dev/test
        System.setProperty("simtrade.faultInjector.enabled", "true");
        assertTrue(FaultInjector.isEnabled());
        FaultInjector.setFailMidTrade(true);
        assertThrows(IllegalStateException.class, () -> FaultInjector.checkpoint("test"));
    }

    @Test
    public void testSEC04_LogoutRejectsGetAndAllowsPost() throws Exception {
        LogoutServlet servlet = new LogoutServlet() {};
        AtomicBoolean invalidated = new AtomicBoolean(false);
        AtomicInteger errorCode = new AtomicInteger(0);

        HttpSession session = (HttpSession) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpSession.class},
                (proxy, method, args) -> {
                    if ("invalidate".equals(method.getName())) invalidated.set(true);
                    return null;
                });

        HttpServletRequest req = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getSession" -> session;
                    case "getContextPath" -> "/paper-trading";
                    default -> null;
                });

        HttpServletResponse resp = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (proxy, method, args) -> {
                    if ("sendError".equals(method.getName())) errorCode.set((Integer) args[0]);
                    return null;
                });

        // GET /logout -> 405, session NOT invalidated
        var doGet = LogoutServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        doGet.setAccessible(true);
        doGet.invoke(servlet, req, resp);
        assertEquals(HttpServletResponse.SC_METHOD_NOT_ALLOWED, errorCode.get());
        assertFalse(invalidated.get(), "GET /logout must never invalidate session");

        // POST /logout -> session invalidated
        var doPost = LogoutServlet.class.getDeclaredMethod("doPost", HttpServletRequest.class, HttpServletResponse.class);
        doPost.setAccessible(true);
        doPost.invoke(servlet, req, resp);
        assertTrue(invalidated.get(), "POST /logout must invalidate session");
    }

    @Test
    public void testOPS01_HealthAndReadinessEndpoints() throws Exception {
        HealthServlet healthServlet = new HealthServlet();
        StringWriter healthOut = new StringWriter();
        AtomicInteger healthStatus = new AtomicInteger(0);

        HttpServletRequest req = (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletRequest.class}, (p, m, a) -> null);

        HttpServletResponse healthResp = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (p, m, a) -> switch (m.getName()) {
                    case "setStatus" -> { healthStatus.set((Integer) a[0]); yield null; }
                    case "getWriter" -> new PrintWriter(healthOut);
                    default -> null;
                });

        var healthGet = HealthServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        healthGet.setAccessible(true);
        healthGet.invoke(healthServlet, req, healthResp);
        assertEquals(200, healthStatus.get());
        assertEquals("{\"status\":\"UP\"}", healthOut.toString());

        // Ready (DB UP)
        ReadinessServlet readyUp = new ReadinessServlet(timeout -> true);
        StringWriter upOut = new StringWriter();
        AtomicInteger upStatus = new AtomicInteger(0);
        HttpServletResponse upResp = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (p, m, a) -> switch (m.getName()) {
                    case "setStatus" -> { upStatus.set((Integer) a[0]); yield null; }
                    case "getWriter" -> new PrintWriter(upOut);
                    default -> null;
                });
        var readyGet = ReadinessServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        readyGet.setAccessible(true);
        readyGet.invoke(readyUp, req, upResp);
        assertEquals(200, upStatus.get());
        assertEquals("{\"status\":\"READY\",\"database\":\"UP\"}", upOut.toString());

        // Not Ready (DB DOWN) -> 503, no secret leak
        ReadinessServlet readyDown = new ReadinessServlet(timeout -> false);
        StringWriter downOut = new StringWriter();
        AtomicInteger downStatus = new AtomicInteger(0);
        HttpServletResponse downResp = (HttpServletResponse) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{HttpServletResponse.class},
                (p, m, a) -> switch (m.getName()) {
                    case "setStatus" -> { downStatus.set((Integer) a[0]); yield null; }
                    case "getWriter" -> new PrintWriter(downOut);
                    default -> null;
                });
        readyGet.invoke(readyDown, req, downResp);
        assertEquals(503, downStatus.get());
        assertEquals("{\"status\":\"NOT_READY\",\"database\":\"DOWN\"}", downOut.toString());
    }
}
