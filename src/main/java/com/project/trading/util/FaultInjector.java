package com.project.trading.util;

/**
 * Development/test-only ACID rollback fault injector.
 * Disabled by default in production; requires explicit -Dsimtrade.faultInjector.enabled=true.
 */
public class FaultInjector {
    public static volatile boolean failMidTrade = false;

    public static boolean isEnabled() {
        return Boolean.parseBoolean(System.getProperty("simtrade.faultInjector.enabled", "false"));
    }

    public static void setFailMidTrade(boolean enabled) {
        if (!isEnabled()) {
            throw new IllegalStateException("Fault injection is disabled in production mode.");
        }
        failMidTrade = enabled;
    }

    public static void checkpoint(String where) {
        if (isEnabled() && failMidTrade) {
            throw new IllegalStateException("Injected failure");
        }
    }
}
