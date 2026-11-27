package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.WebhookDispatchRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WebhookWorkerTest {
    private static final String DESTINATION = "https://example.com/hook";
    private static final URI DESTINATION_URI = URI.create(DESTINATION);

    private DeliveryStore deliveryStore;
    private RestClient restClient;
    private MockRestServiceServer mockServer;
    private TaskScheduler scheduler;
    private WebhookWorker worker;
    private final List<Runnable> scheduledTasks = new ArrayList<>();
    private final List<Instant> scheduledTimes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        deliveryStore = mock(DeliveryStore.class);
        RestClient.Builder clientBuilder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(clientBuilder).build();
        restClient = clientBuilder.build();
        scheduler = mock(TaskScheduler.class);
        DestinationUrlValidator validator = mockValidator();
        AsyncTaskExecutor directExecutor = Runnable::run;
        doAnswer(invocation -> {
            scheduledTasks.add(invocation.getArgument(0));
            scheduledTimes.add(invocation.getArgument(1));
            return mock(ScheduledFuture.class);
        }).when(scheduler).schedule(any(Runnable.class), any(Instant.class));

        worker = new WebhookWorker(restClient, new PerDestinationRateLimiter(10, 10, 600_000),
                deliveryStore, validator, directExecutor, scheduler);
    }

    @Test
    void recordsSuccessfulHttp200Delivery() {
        mockServer.expect(requestTo(DESTINATION_URI))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("accepted", MediaType.TEXT_PLAIN));

        assertTrue(worker.deliver("job-200", request()));

        verify(deliveryStore).completeAttempt("job-200", 1, "success", 200, "accepted", null);
        mockServer.verify();
    }

    @Test
    void recordsAndRetriesHttp429And500Responses() {
        expectStatus(HttpStatus.TOO_MANY_REQUESTS, "slow down");
        expectStatus(HttpStatus.INTERNAL_SERVER_ERROR, "server error");

        worker.deliver("job-retry", request());
        scheduledTasks.get(0).run();

        verify(deliveryStore).completeAttempt(eq("job-retry"), eq(1), eq("retrying"),
                eq(429), anyString(), anyString());
        verify(deliveryStore).completeAttempt(eq("job-retry"), eq(2), eq("retrying"),
                eq(500), anyString(), anyString());
        assertEquals(2, scheduledTasks.size());
        mockServer.verify();
    }

    @Test
    void retriesTimeoutAndStopsAfterThreeRetriesWithExponentialBackoff() {
        for (int i = 0; i < 4; i++) {
            mockServer.expect(requestTo(DESTINATION_URI))
                    .andExpect(method(HttpMethod.POST))
                    .andRespond(request -> {
                        throw new IOException("Read timed out");
                    });
        }

        Instant firstAttempt = Instant.now();
        worker.deliver("job-timeout", request());
        assertDelay(firstAttempt, scheduledTimes.get(0), 2_000);

        Instant secondAttempt = Instant.now();
        scheduledTasks.get(0).run();
        assertDelay(secondAttempt, scheduledTimes.get(1), 4_000);

        Instant thirdAttempt = Instant.now();
        scheduledTasks.get(1).run();
        assertDelay(thirdAttempt, scheduledTimes.get(2), 8_000);

        scheduledTasks.get(2).run();
        verify(deliveryStore, times(4)).beginAttempt(eq("job-timeout"), anyInt());
        verify(deliveryStore).completeAttempt(eq("job-timeout"), eq(4), eq("failed"),
                isNull(), isNull(), argThat((String error) ->
                        error != null && error.contains("Read timed out")));
        assertEquals(3, scheduledTasks.size());
        mockServer.verify();
    }

    @Test
    void marksDeliveryFailedWhenWorkerQueueRejectsIt() {
        AsyncTaskExecutor rejectedExecutor = task -> {
            throw new RejectedExecutionException("queue full");
        };
        WebhookWorker rejectedWorker = new WebhookWorker(restClient,
                new PerDestinationRateLimiter(10, 10, 600_000), deliveryStore,
                mockValidator(), rejectedExecutor, scheduler);

        assertFalse(rejectedWorker.deliver("job-rejected", request()));

        verify(deliveryStore).markFailed("job-rejected", "Delivery worker queue is full");
    }

    @Test
    void marksTheCurrentAttemptFailedWhenItsWorkerThreadIsInterrupted() throws Exception {
        AsyncTaskExecutor interruptedExecutor = task -> {
            Thread thread = new Thread(() -> {
                Thread.currentThread().interrupt();
                task.run();
            });
            thread.start();
            try {
                thread.join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new RejectedExecutionException("test thread interrupted", ex);
            }
        };
        WebhookWorker interruptedWorker = new WebhookWorker(restClient,
                new PerDestinationRateLimiter(10, 10, 600_000), deliveryStore,
                mockValidator(), interruptedExecutor, scheduler);

        assertTrue(interruptedWorker.deliver("job-interrupted", request()));

        verify(deliveryStore).completeAttempt("job-interrupted", 1, "failed",
                null, null, "Delivery worker thread was interrupted");
    }

    @Test
    void marksUnexpectedBackgroundExceptionsAsFailed() {
        DestinationUrlValidator failingValidator = mock(DestinationUrlValidator.class);
        when(failingValidator.validate(DESTINATION))
                .thenThrow(new IllegalStateException("unexpected failure"));
        WebhookWorker failingWorker = new WebhookWorker(restClient,
                new PerDestinationRateLimiter(10, 10, 600_000), deliveryStore,
                failingValidator, Runnable::run, scheduler);

        failingWorker.deliver("job-unexpected", request());

        verify(deliveryStore).completeAttempt("job-unexpected", 1, "failed",
                null, null, "unexpected failure");
    }

    @Test
    void schedulesRateLimitedJobsWithoutConsumingAWorkerThread() {
        PerDestinationRateLimiter limiter = new PerDestinationRateLimiter(10, 10, 600_000);
        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire(DESTINATION));
        }
        AsyncTaskExecutor executor = task -> {
            throw new AssertionError("rate-limited delivery must be scheduled, not run");
        };
        WebhookWorker rateLimitedWorker = new WebhookWorker(restClient, limiter,
                deliveryStore, mockValidator(), executor, scheduler);

        assertTrue(rateLimitedWorker.deliver("job-rate-limited", request()));

        assertEquals(1, scheduledTasks.size());
        verify(deliveryStore, times(0)).beginAttempt(anyString(), anyInt());
    }

    private void expectStatus(HttpStatus status, String body) {
        mockServer.expect(requestTo(DESTINATION_URI))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(status).body(body));
    }

    private DestinationUrlValidator mockValidator() {
        DestinationUrlValidator validator = mock(DestinationUrlValidator.class);
        when(validator.validate(DESTINATION)).thenReturn(DESTINATION_URI);
        return validator;
    }

    private WebhookDispatchRequest request() {
        return new WebhookDispatchRequest(DESTINATION, "event-1", Map.of("value", 1));
    }

    private void assertDelay(Instant start, Instant scheduled, long expectedMillis) {
        long actualMillis = Duration.between(start, scheduled).toMillis();
        assertTrue(Math.abs(actualMillis - expectedMillis) < 1_000,
                "expected a " + expectedMillis + " ms delay but was " + actualMillis + " ms");
    }
}
