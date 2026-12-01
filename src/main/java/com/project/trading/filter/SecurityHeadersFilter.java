package com.project.trading.filter;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * Applies defensive HTTP security headers and cache-control policies
 * compatible with Vaadin Flow 24.3, @Push WebSockets, and TradingView Lightweight Charts.
 */
@WebFilter(filterName = "SecurityHeadersFilter", urlPatterns = {"/*"})
public class SecurityHeadersFilter implements Filter {

    // Vaadin Flow 24.3 requires:
    // - 'unsafe-inline' and 'unsafe-eval' in script-src (FlowClient evaluates dynamic UIDL/loadOnDemand via new Function)
    // - 'unsafe-inline' in style-src (Lumo & Vaadin component inline styles)
    // - https://fonts.googleapis.com & https://fonts.gstatic.com for Inter/JetBrains Mono fonts
    // - ws: wss: in connect-src for Vaadin @Push Atmosphere WebSocket transport
    // Wildcard '*' hosts are strictly excluded.
    public static final String CSP_POLICY =
            "default-src 'self'; " +
            "script-src 'self' 'unsafe-inline' 'unsafe-eval'; " +
            "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; " +
            "img-src 'self' data: blob:; " +
            "font-src 'self' data: https://fonts.gstatic.com; " +
            "connect-src 'self' ws: wss:; " +
            "frame-ancestors 'self'; " +
            "base-uri 'self'; " +
            "form-action 'self'";

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (response instanceof HttpServletResponse resp) {
            resp.setHeader("X-Content-Type-Options", "nosniff");
            resp.setHeader("X-Frame-Options", "SAMEORIGIN");
            resp.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
            resp.setHeader("Content-Security-Policy", CSP_POLICY);

            if (request instanceof HttpServletRequest req) {
                String path = req.getRequestURI();
                if (path != null && (path.contains("/ui/") || path.contains("/app/") || path.contains("/admin/") || path.contains("/legacy/"))) {
                    resp.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, private");
                    resp.setHeader("Pragma", "no-cache");
                }
            }
        }
        chain.doFilter(request, response);
    }

    @Override
    public void destroy() {
    }
}
