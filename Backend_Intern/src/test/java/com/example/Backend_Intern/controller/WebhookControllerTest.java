package com.example.Backend_Intern.controller;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.model.WebhookDispatchRequest;
import com.example.Backend_Intern.service.DestinationUrlValidator;
import com.example.Backend_Intern.service.DeliveryStore;
import com.example.Backend_Intern.service.PerDestinationRateLimiter;
import com.example.Backend_Intern.service.WebhookWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.timeout;

class WebhookControllerTest {

    private DeliveryStore deliveryStore;
    private WebhookWorker worker;
    private DestinationUrlValidator validator;
    private WebhookController controller;

    @BeforeEach
    void setUp() {
        deliveryStore = mock(DeliveryStore.class);
        worker = mock(WebhookWorker.class);
        validator = mock(DestinationUrlValidator.class);
        controller = new WebhookController(worker, deliveryStore, validator);
    }

    @Test
    void dispatchRejectsMissingFields() {
        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest(null, "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void dispatchRejectsInvalidUrl() {
        when(validator.validate("ftp://example.com/hook"))
                .thenThrow(new IllegalArgumentException("destinationUrl must be public HTTP or HTTPS"));

        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest("ftp://example.com/hook", "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void dispatchReturnsAcceptedAfterQueueingTheDelivery() {
        String destination = "https://example.com/hook";
        when(validator.validate(destination)).thenReturn(URI.create(destination));
        when(worker.deliver(anyString(), any())).thenReturn(true);

        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest(destination, "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        verify(deliveryStore).save(any(DeliveryRecord.class));
        verify(worker).deliver(anyString(), any());
    }

    @Test
    void dispatchReturnsServiceUnavailableWhenWorkerQueueRejectsTheJob() {
        String destination = "https://example.com/hook";
        when(validator.validate(destination)).thenReturn(URI.create(destination));
        when(worker.deliver(anyString(), any())).thenReturn(false);

        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest(destination, "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        verify(deliveryStore).save(any(DeliveryRecord.class));
    }

    @Test
    void dispatchReturnsAcceptedWhileSlowDownstreamIsStillProcessing() throws Exception {
        CountDownLatch downstreamStarted = new CountDownLatch(1);
        CountDownLatch downstreamCompleted = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            downstreamStarted.countDown();
            try {
                Thread.sleep(800);
                byte[] response = "accepted".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(response);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                downstreamCompleted.countDown();
                exchange.close();
            }
        });
        server.start();

        String destination = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.initialize();

        try {
            DestinationUrlValidator asyncValidator = mock(DestinationUrlValidator.class);
            when(asyncValidator.validate(destination)).thenReturn(URI.create(destination));
            WebhookWorker asyncWorker = new WebhookWorker(RestClient.builder().build(),
                    new PerDestinationRateLimiter(10, 10, 600_000),
                    deliveryStore, asyncValidator, executor, scheduler);
            WebhookController asyncController =
                    new WebhookController(asyncWorker, deliveryStore, asyncValidator);

            long start = System.nanoTime();
            ResponseEntity<?> response = asyncController.dispatch(
                    new WebhookDispatchRequest(destination, "event-slow", Map.of("value", 1)));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
            assertTrue(elapsedMillis < 500, "dispatch should not wait for the downstream response");
            assertTrue(downstreamStarted.await(2, TimeUnit.SECONDS));
            assertTrue(downstreamCompleted.await(3, TimeUnit.SECONDS));
            verify(deliveryStore, timeout(2_000)).completeAttempt(
                    anyString(), eq(1), eq("success"), eq(200), anyString(), eq(null));
        } finally {
            executor.shutdown();
            scheduler.shutdown();
            server.stop(0);
        }
    }

    @Test
    void getStatusReturnsSavedDelivery() {
        DeliveryRecord record = new DeliveryRecord(
                "job-123", "https://example.com/hook", "event-1", Map.of());
        when(deliveryStore.find("job-123")).thenReturn(Optional.of(record));

        ResponseEntity<?> response = controller.getStatus("job-123");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
    }

    @Test
    void getStatusReturnsNotFoundForUnknownJob() {
        when(deliveryStore.find("missing-job")).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.getStatus("missing-job");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
