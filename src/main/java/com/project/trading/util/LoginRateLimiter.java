package com.project.trading.util;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe, auto-decaying brute-force login rate limiter with bounded periodic eviction.
 * Tracks failed attempts per (username + clientIp) and per clientIp independently
 * without permanent account lockout (prevents DoS account locking).
 *
 * Operational notes:
 * - Counters are JVM-local and reset upon application restart.
 * - Behind a reverse proxy, configure Tomcat's RemoteIpValve with trusted internalProxies
 *   rather than trusting arbitrary client-supplied X-Forwarded-For headers.
 */
public class LoginRateLimiter {

    private static final int DEFAULT_MAX_ATTEMPTS = Integer.parseInt(
            System.getProperty("simtrade.auth.maxAttempts", "5"));
    private static final int DEFAULT_IP_MAX_ATTEMPTS = Integer.parseInt(
            System.getProperty("simtrade.auth.ipMaxAttempts", "20"));
    private static final long DEFAULT_WINDOW_SECONDS = Long.parseLong(
            System.getProperty("simtrade.auth.lockWindowSeconds", "900")); // 15 minutes
    private static final int DEFAULT_MAX_TRACKED_KEYS = 10_000;

    private static final LoginRateLimiter INSTANCE = new LoginRateLimiter();

    private final int maxUserIpAttempts;
    private final int maxIpAttempts;
    private final long windowSeconds;
    private final int maxTrackedKeys;

    private record AttemptRecord(int count, Instant windowStart) {}

    private final Map<String, AttemptRecord> userIpAttempts = new ConcurrentHashMap<>();
    private final Map<String, AttemptRecord> ipAttempts = new ConcurrentHashMap<>();
    private final AtomicBoolean evictionRunning = new AtomicBoolean(false);
    private ScheduledExecutorService evictionScheduler;

    public static LoginRateLimiter getInstance() {
        return INSTANCE;
    }

    public LoginRateLimiter() {
        this(DEFAULT_MAX_ATTEMPTS, DEFAULT_IP_MAX_ATTEMPTS, DEFAULT_WINDOW_SECONDS);
    }

    public LoginRateLimiter(int maxUserIpAttempts, int maxIpAttempts, long windowSeconds) {
        this(maxUserIpAttempts, maxIpAttempts, windowSeconds, DEFAULT_MAX_TRACKED_KEYS);
    }

    public LoginRateLimiter(int maxUserIpAttempts, int maxIpAttempts, long windowSeconds, int maxTrackedKeys) {
        this.maxUserIpAttempts = Math.max(1, maxUserIpAttempts);
        this.maxIpAttempts = Math.max(1, maxIpAttempts);
        this.windowSeconds = Math.max(1, windowSeconds);
        this.maxTrackedKeys = Math.max(1, maxTrackedKeys);
    }

    public boolean isBlocked(String username, String clientIp) {
        return isBlocked(username, clientIp, Instant.now());
    }

    public boolean isBlocked(String username, String clientIp, Instant now) {
        String ipKey = normalizeIp(clientIp);
        if (isKeyBlocked(ipAttempts, ipKey, maxIpAttempts, now)) {
            return true;
        }
        String userKey = buildUserIpKey(username, ipKey);
        return isKeyBlocked(userIpAttempts, userKey, maxUserIpAttempts, now);
    }

    public void recordFailure(String username, String clientIp) {
        recordFailure(username, clientIp, Instant.now());
    }

    public void recordFailure(String username, String clientIp, Instant now) {
        String ipKey = normalizeIp(clientIp);
        incrementKey(ipAttempts, ipKey, now);
        String userKey = buildUserIpKey(username, ipKey);
        incrementKey(userIpAttempts, userKey, now);
    }

    public synchronized void startEviction(long intervalSeconds) {
        if (evictionRunning.compareAndSet(false, true)) {
            evictionScheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "LoginRateLimiter-Evictor");
                    t.setDaemon(true);
                    return t;
                }
            });
            long interval = intervalSeconds <= 0 ? 300 : intervalSeconds;
            evictionScheduler.scheduleWithFixedDelay(() -> {
                try {
                    evictExpiredEntries(Instant.now());
                } catch (Throwable ignored) {}
            }, interval, interval, TimeUnit.SECONDS);
        }
    }

    public synchronized void shutdown() {
        if (evictionRunning.compareAndSet(true, false)) {
            if (evictionScheduler != null) {
                evictionScheduler.shutdownNow();
                evictionScheduler = null;
            }
        }
    }

    public boolean isEvictionRunning() {
        return evictionRunning.get();
    }

    public int evictExpiredEntries(Instant now) {
        int removed = 0;
        removed += evictMap(userIpAttempts, now);
        removed += evictMap(ipAttempts, now);
        return removed;
    }

    public int getTrackedUserIpCount() {
        return userIpAttempts.size();
    }

    public int getTrackedIpCount() {
        return ipAttempts.size();
    }

    private int evictMap(Map<String, AttemptRecord> map, Instant now) {
        int removed = 0;
        for (Map.Entry<String, AttemptRecord> entry : map.entrySet()) {
            AttemptRecord rec = entry.getValue();
            if (rec != null && now.isAfter(rec.windowStart().plusSeconds(windowSeconds))) {
                if (map.remove(entry.getKey(), rec)) {
                    removed++;
                }
            }
        }
        return removed;
    }

    public void recordSuccess(String username, String clientIp) {
        String ipKey = normalizeIp(clientIp);
        String userKey = buildUserIpKey(username, ipKey);
        userIpAttempts.remove(userKey);
    }

    public void clearAll() {
        userIpAttempts.clear();
        ipAttempts.clear();
    }

    private boolean isKeyBlocked(Map<String, AttemptRecord> map, String key, int limit, Instant now) {
        AttemptRecord rec = map.get(key);
        if (rec == null) return false;
        if (now.isAfter(rec.windowStart().plusSeconds(windowSeconds))) {
            map.remove(key, rec);
            return false;
        }
        return rec.count() >= limit;
    }

    private void incrementKey(Map<String, AttemptRecord> map, String key, Instant now) {
        if (!map.containsKey(key) && map.size() >= maxTrackedKeys) {
            synchronized (map) {
                if (!map.containsKey(key) && map.size() >= maxTrackedKeys) {
                    evictMap(map, now);
                    while (!map.containsKey(key) && map.size() >= maxTrackedKeys) {
                        String oldestKey = null;
                        Instant oldestTime = null;
                        for (Map.Entry<String, AttemptRecord> entry : map.entrySet()) {
                            AttemptRecord rec = entry.getValue();
                            if (rec != null && (oldestTime == null || rec.windowStart().isBefore(oldestTime))) {
                                oldestTime = rec.windowStart();
                                oldestKey = entry.getKey();
                            }
                        }
                        if (oldestKey == null) {
                            break;
                        }
                        map.remove(oldestKey);
                    }
                }
                computeIncrement(map, key, now);
                return;
            }
        }
        computeIncrement(map, key, now);
    }

    private void computeIncrement(Map<String, AttemptRecord> map, String key, Instant now) {
        map.compute(key, (k, existing) -> {
            if (existing == null || now.isAfter(existing.windowStart().plusSeconds(windowSeconds))) {
                return new AttemptRecord(1, now);
            }
            return new AttemptRecord(existing.count() + 1, existing.windowStart());
        });
    }

    private static String normalizeIp(String ip) {
        return (ip == null || ip.isBlank()) ? "unknown" : ip.trim();
    }

    private static String buildUserIpKey(String username, String normalizedIp) {
        String u = (username == null) ? "" : username.trim().toLowerCase();
        return u + "|" + normalizedIp;
    }
}
