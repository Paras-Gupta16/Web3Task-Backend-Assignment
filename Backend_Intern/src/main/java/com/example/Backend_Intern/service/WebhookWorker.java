package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.model.WebhookDispatchRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Component
public class WebhookWorker {
    private static final Logger log = LoggerFactory.getLogger(WebhookWorker.class);
    private static final int MAX_ATTEMPTS = 3;

    private final RestTemplate restTemplate;
    private final PerDestinationRateLimiter rateLimiter;
    private final DeliveryStore deliveryStore;

    public WebhookWorker(RestTemplate restTemplate, PerDestinationRateLimiter rateLimiter,
                         DeliveryStore deliveryStore) {
        this.restTemplate = restTemplate;
        this.rateLimiter = rateLimiter;
        this.deliveryStore = deliveryStore;
    }

    @Async("webhookTaskExecutor")
    public void deliver(DeliveryRecord record, WebhookDispatchRequest request) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            waitForRateLimit(record.getDestinationUrl());
            record.updateAttempt(attempt, "retrying", null, null, null);

            try {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                HttpEntity<Map<String, Object>> entity =
                        new HttpEntity<>(request.payload(), headers);
                ResponseEntity<String> response =
                        restTemplate.postForEntity(record.getDestinationUrl(), entity, String.class);

                int code = response.getStatusCode().value();
                record.updateAttempt(attempt, "success", code,
                        response.getBody(), null);
                logDelivery(record, code, null);
                return;
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                record.updateAttempt(attempt, attempt == MAX_ATTEMPTS ? "failed" : "retrying",
                        code, ex.getResponseBodyAsString(), ex.getStatusText());
                logDelivery(record, code, ex.getStatusText());
                if (attempt < MAX_ATTEMPTS && isRetryable(code)) {
                    sleepBeforeRetry(attempt);
                    continue;
                }
                return;
            } catch (ResourceAccessException ex) {
                record.updateAttempt(attempt, attempt == MAX_ATTEMPTS ? "failed" : "retrying",
                        null, null, ex.getMessage());
                logDelivery(record, null, ex.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    sleepBeforeRetry(attempt);
                    continue;
                }
                return;
            } catch (Exception ex) {
                record.updateAttempt(attempt, "failed", null, null, ex.getMessage());
                logDelivery(record, null, ex.getMessage());
                return;
            }
        }
    }

    private void waitForRateLimit(String destinationUrl) {
        while (!rateLimiter.tryAcquire(destinationUrl)) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Webhook delivery interrupted", ex);
            }
        }
    }

    private boolean isRetryable(int statusCode) {
        return statusCode == 429 || statusCode >= 500;
    }

    private void sleepBeforeRetry(int attemptNumber) {
        long delayMillis = 2000L << (attemptNumber - 1);
        try {
            Thread.sleep(delayMillis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void logDelivery(DeliveryRecord record, Integer responseCode, String error) {
        log.info("webhook_delivery jobId={} eventId={} destinationUrl={} status={} attempt={} responseCode={} error=\"{}\"",
                record.getJobId(), record.getEventId(), record.getDestinationUrl(),
                record.getStatus(), record.getAttemptCount(), responseCode,
                error == null ? "" : error);
    }
}
