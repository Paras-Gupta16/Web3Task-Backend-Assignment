package com.example.Backend_Intern.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerDestinationRateLimiterTest {

    @Test
    void allowsBurstThenBlocksUntilRefill() {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter(10, 10, 600_000);

        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire("https://example.com/hook"));
        }

        assertFalse(limiter.tryAcquire("https://example.com/hook"));
    }

    @Test
    void keepsLimitsSeparatePerDestination() {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter(10, 10, 600_000);

        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire("https://one.example/hook");
        }

        assertTrue(limiter.tryAcquire("https://two.example/hook"));
    }

    @Test
    void enforcesOneSharedBucketDuringConcurrentRequests() throws Exception {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter(10, 10, 600_000);
        ExecutorService executor = Executors.newFixedThreadPool(20);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                results.add(executor.submit(() -> limiter.tryAcquire("https://one.example/hook")));
            }

            long acquired = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    acquired++;
                }
            }
            assertEquals(10, acquired);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void replacesBucketsAfterTheirConfiguredIdlePeriod() throws Exception {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter(10, 1, 1);
        String destination = "https://idle.example/hook";

        assertTrue(limiter.tryAcquire(destination));
        assertFalse(limiter.tryAcquire(destination));
        Thread.sleep(10);

        assertTrue(limiter.tryAcquire(destination));
    }
}
