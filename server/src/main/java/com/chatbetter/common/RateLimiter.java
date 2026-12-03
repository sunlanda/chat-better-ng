package com.chatbetter.common;

import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Small in-process token bucket. Good enough for a single-container private
 * deployment; a clustered deployment should put this behind Redis or the
 * reverse proxy instead (documented in docs/deployment.md).
 */
@Component
public class RateLimiter {

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong operations = new AtomicLong();

    public boolean allow(String key, int perMinute, int burst) {
        int capacity = Math.max(1, burst);
        double refillPerSecond = Math.max(0.01, perMinute / 60.0);
        long now = System.nanoTime();
        Bucket bucket = buckets.computeIfAbsent(key, ignored -> new Bucket(capacity, now));
        boolean allowed = bucket.tryAcquire(capacity, refillPerSecond, now);
        if ((operations.incrementAndGet() & 1023) == 0) {
            cleanup(now);
        }
        return allowed;
    }

    private void cleanup(long now) {
        long staleNanos = 15L * 60 * 1_000_000_000;
        Iterator<Map.Entry<String, Bucket>> iterator = buckets.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Bucket> entry = iterator.next();
            if (now - entry.getValue().lastAccess > staleNanos) {
                iterator.remove();
            }
        }
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;
        private volatile long lastAccess;

        private Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
            this.lastAccess = now;
        }

        private synchronized boolean tryAcquire(int capacity, double refillPerSecond, long now) {
            double elapsed = Math.max(0, now - lastRefill) / 1_000_000_000.0;
            tokens = Math.min(capacity, tokens + elapsed * refillPerSecond);
            lastRefill = now;
            lastAccess = now;
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return true;
            }
            return false;
        }
    }
}
