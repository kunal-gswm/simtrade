package com.project.trading.servlet;

import com.project.trading.util.DBConnection;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.Connection;

/**
 * Operational readiness endpoint.
 * Verifies MySQL connectivity with a bounded 2-second timeout without leaking
 * JDBC URLs, credentials, SQL errors, or stack traces.
 */
@WebServlet(name = "ReadinessServlet", urlPatterns = {"/ready"})
public class ReadinessServlet extends HttpServlet {

    @FunctionalInterface
    public interface DatabaseHealthChecker {
        boolean isHealthy(int timeoutSeconds);
    }

    private final DatabaseHealthChecker dbChecker;

    public ReadinessServlet() {
        this(timeoutSeconds -> {
            try (Connection c = DBConnection.getConnection()) {
                return c != null && c.isValid(timeoutSeconds);
            } catch (Throwable t) {
                return false;
            }
        });
    }

    public ReadinessServlet(DatabaseHealthChecker dbChecker) {
        this.dbChecker = dbChecker;
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");

        boolean dbUp = false;
        try {
            dbUp = dbChecker.isHealthy(2);
        } catch (Throwable ignored) {
            dbUp = false;
        }

        if (dbUp) {
            resp.setStatus(HttpServletResponse.SC_OK);
            resp.getWriter().write("{\"status\":\"READY\",\"database\":\"UP\"}");
        } else {
            resp.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            resp.getWriter().write("{\"status\":\"NOT_READY\",\"database\":\"DOWN\"}");
        }
    }
}
