package com.example.Backend_Intern.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerDestinationRateLimiterTest {

    @Test
    void allowsBurstThenBlocksUntilRefill() {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter();

        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire("https://example.com/hook"));
        }

        assertFalse(limiter.tryAcquire("https://example.com/hook"));
    }

    @Test
    void keepsLimitsSeparatePerDestination() {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter();

        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire("https://one.example/hook");
        }

        assertTrue(limiter.tryAcquire("https://two.example/hook"));
    }
}
