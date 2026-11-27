package com.example.Backend_Intern.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class PerDestinationRateLimiter {
    private final double tokensPerSecond;
    private final double burstCapacity;
    private final long bucketIdleNanos;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public PerDestinationRateLimiter(
            @Value("${webhook.rate-limit.tokens-per-second:10}") double tokensPerSecond,
            @Value("${webhook.rate-limit.burst-capacity:10}") double burstCapacity,
            @Value("${webhook.rate-limit.bucket-idle-ms:600000}") long bucketIdleMillis) {
        if (tokensPerSecond <= 0 || burstCapacity < 1 || bucketIdleMillis <= 0) {
            throw new IllegalArgumentException("Rate limit, burst capacity, and bucket idle time must be positive");
        }
        this.tokensPerSecond = tokensPerSecond;
        this.burstCapacity = burstCapacity;
        this.bucketIdleNanos = bucketIdleMillis * 1_000_000L;
    }

    public boolean tryAcquire(String destinationUrl) {
        long now = System.nanoTime();
        AtomicBoolean acquired = new AtomicBoolean();
        buckets.compute(destinationUrl, (key, bucket) -> {
            Bucket current = bucket == null || isExpired(bucket, now)
                    ? new Bucket(burstCapacity, now)
                    : bucket;
            acquired.set(current.tryAcquire(now, tokensPerSecond));
            return current;
        });
        return acquired.get();
    }

    public long nanosUntilNextToken(String destinationUrl) {
        long now = System.nanoTime();
        AtomicLong waitNanos = new AtomicLong();
        buckets.compute(destinationUrl, (key, bucket) -> {
            Bucket current = bucket == null || isExpired(bucket, now)
                    ? new Bucket(burstCapacity, now)
                    : bucket;
            waitNanos.set(current.nanosUntilNextToken(now, tokensPerSecond));
            return current;
        });
        return waitNanos.get();
    }

    @Scheduled(fixedDelayString = "${webhook.rate-limit.cleanup-interval-ms:60000}")
    public void cleanupExpiredBuckets() {
        long now = System.nanoTime();
        buckets.forEach((destination, bucket) ->
                buckets.computeIfPresent(destination,
                        (key, current) -> isExpired(current, now) ? null : current));
    }

    private boolean isExpired(Bucket bucket, long now) {
        return now - bucket.lastAccessNanos >= bucketIdleNanos;
    }

    private static final class Bucket {
        private double tokens;
        private final double burstCapacity;
        private long lastRefillNanos;
        private long lastAccessNanos;

        private Bucket(double burstCapacity, long now) {
            this.tokens = burstCapacity;
            this.burstCapacity = burstCapacity;
            this.lastRefillNanos = now;
            this.lastAccessNanos = now;
        }

        private boolean tryAcquire(long now, double tokensPerSecond) {
            refill(now, tokensPerSecond);
            lastAccessNanos = now;
            if (tokens < 1.0) {
                return false;
            }
            tokens -= 1.0;
            return true;
        }

        private long nanosUntilNextToken(long now, double tokensPerSecond) {
            refill(now, tokensPerSecond);
            lastAccessNanos = now;
            return tokens >= 1.0 ? 0
                    : Math.max(1L, (long) Math.ceil((1.0 - tokens) * 1_000_000_000.0 / tokensPerSecond));
        }

        private void refill(long now, double tokensPerSecond) {
            double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
            tokens = Math.min(burstCapacity, tokens + elapsedSeconds * tokensPerSecond);
            lastRefillNanos = now;
        }
    }
}
