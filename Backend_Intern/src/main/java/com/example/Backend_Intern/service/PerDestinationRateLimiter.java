package com.example.Backend_Intern.service;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

@Component
public class PerDestinationRateLimiter {
    private static final double TOKENS_PER_SECOND = 10.0;
    private static final double BURST_CAPACITY = 10.0;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public boolean tryAcquire(String destinationUrl) {
        return buckets.computeIfAbsent(destinationUrl, key -> new Bucket()).tryAcquire();
    }

    private static final class Bucket {
        private double tokens = BURST_CAPACITY;
        private long lastRefillNanos = System.nanoTime();

        private synchronized boolean tryAcquire() {
            refill();
            if (tokens < 1.0) {
                return false;
            }
            tokens -= 1.0;
            return true;
        }

        private void refill() {
            long now = System.nanoTime();
            double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
            tokens = Math.min(BURST_CAPACITY, tokens + elapsedSeconds * TOKENS_PER_SECOND);
            lastRefillNanos = now;
        }
    }
}
