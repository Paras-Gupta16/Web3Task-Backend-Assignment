package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.WebhookDispatchRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import java.net.URI;
import java.time.Instant;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;

@Component
public class WebhookWorker {
    private static final Logger log = LoggerFactory.getLogger(WebhookWorker.class);
    private static final int MAX_RETRIES = 3;

    private final RestClient restClient;
    private final PerDestinationRateLimiter rateLimiter;
    private final DeliveryStore deliveryStore;
    private final DestinationUrlValidator destinationUrlValidator;
    private final AsyncTaskExecutor executor;
    private final TaskScheduler scheduler;

    public WebhookWorker(RestClient restClient, PerDestinationRateLimiter rateLimiter,
                         DeliveryStore deliveryStore, DestinationUrlValidator destinationUrlValidator,
                         @Qualifier("webhookTaskExecutor") AsyncTaskExecutor webhookTaskExecutor,
                         @Qualifier("webhookScheduler") TaskScheduler webhookScheduler) {
        this.restClient = restClient;
        this.rateLimiter = rateLimiter;
        this.deliveryStore = deliveryStore;
        this.destinationUrlValidator = destinationUrlValidator;
        this.executor = webhookTaskExecutor;
        this.scheduler = webhookScheduler;
    }

    public boolean deliver(String jobId, WebhookDispatchRequest request) {
        try {
            return dispatch(jobId, request, 1);
        } catch (RuntimeException ex) {
            failJob(jobId, ex.getMessage());
            log.error("webhook_delivery_dispatch_failed jobId={} eventId={} error={}",
                    jobId, request.eventId(), safeError(ex.getMessage()), ex);
            return false;
        }
    }

    private boolean dispatch(String jobId, WebhookDispatchRequest request, int attemptNumber) {
        if (Thread.currentThread().isInterrupted()) {
            failJob(jobId, "Delivery scheduling was interrupted");
            Thread.currentThread().interrupt();
            return false;
        }

        if (!rateLimiter.tryAcquire(request.destinationUrl())) {
            return schedule(jobId, request, attemptNumber,
                    rateLimiter.nanosUntilNextToken(request.destinationUrl()));
        }

        try {
            executor.execute(() -> runAttemptSafely(jobId, request, attemptNumber));
            return true;
        } catch (RejectedExecutionException ex) {
            failJob(jobId, "Delivery worker queue is full");
            log.error("webhook_delivery_enqueue_failed jobId={} eventId={} reason={}",
                    jobId, request.eventId(), ex.getMessage(), ex);
            return false;
        }
    }

    private void runAttemptSafely(String jobId, WebhookDispatchRequest request, int attemptNumber) {
        try {
            performAttempt(jobId, request, attemptNumber);
        } catch (RuntimeException ex) {
            finishUnexpectedFailure(jobId, request, attemptNumber, true, ex.getMessage(), ex);
        }
    }

    private void performAttempt(String jobId, WebhookDispatchRequest request, int attemptNumber) {
        boolean attemptStarted = false;
        try {
            deliveryStore.beginAttempt(jobId, attemptNumber);
            attemptStarted = true;
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                completeAttempt(jobId, request, attemptNumber, "failed", null, null,
                        "Delivery worker thread was interrupted");
                return;
            }

            URI destination = destinationUrlValidator.validate(request.destinationUrl());
            ResponseEntity<String> response = restClient.post()
                    .uri(destination)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request.payload())
                    .retrieve()
                    .toEntity(String.class);
            int responseCode = response.getStatusCode().value();

            if (response.getStatusCode().is2xxSuccessful()) {
                completeAttempt(jobId, request, attemptNumber, "success", responseCode,
                        response.getBody(), null);
                return;
            }

            String error = "Unexpected HTTP response: " + responseCode;
            handleFailure(jobId, request, attemptNumber, responseCode, response.getBody(), error,
                    isRetryable(responseCode));
        } catch (RestClientResponseException ex) {
            int responseCode = ex.getStatusCode().value();
            String error = ex.getStatusText();
            handleFailure(jobId, request, attemptNumber, responseCode,
                    ex.getResponseBodyAsString(), error, isRetryable(responseCode));
        } catch (ResourceAccessException ex) {
            if (isInterrupted(ex)) {
                Thread.currentThread().interrupt();
                finishUnexpectedFailure(jobId, request, attemptNumber, attemptStarted,
                        "Delivery worker thread was interrupted", ex);
                return;
            }
            handleFailure(jobId, request, attemptNumber, null, null,
                    ex.getMessage(), true);
        } catch (RuntimeException ex) {
            if (isInterrupted(ex)) {
                Thread.currentThread().interrupt();
            }
            finishUnexpectedFailure(jobId, request, attemptNumber, attemptStarted,
                    ex.getMessage(), ex);
        }
    }

    private void handleFailure(String jobId, WebhookDispatchRequest request, int attemptNumber,
                               Integer responseCode, String responseBody, String error, boolean retryable) {
        boolean retry = retryable && attemptNumber <= MAX_RETRIES
                && !Thread.currentThread().isInterrupted();
        String status = retry ? "retrying" : "failed";
        completeAttempt(jobId, request, attemptNumber, status, responseCode, responseBody, error);
        if (retry) {
            long backoffMillis = 2_000L << (attemptNumber - 1);
            if (!schedule(jobId, request, attemptNumber + 1, backoffMillis * 1_000_000L)) {
                completeAttempt(jobId, request, attemptNumber, "failed", responseCode, responseBody,
                        "Retry could not be scheduled");
            }
        }
    }

    private void completeAttempt(String jobId, WebhookDispatchRequest request, int attemptNumber,
                                 String status, Integer responseCode, String responseBody, String error) {
        deliveryStore.completeAttempt(jobId, attemptNumber, status, responseCode, responseBody, error);
        log.info("webhook_delivery jobId={} eventId={} destinationHost={} status={} attempt={} responseCode={} error=\"{}\" completedAt={}",
                jobId, request.eventId(), host(request.destinationUrl()), status, attemptNumber,
                responseCode, safeError(error), Instant.now());
    }

    private void finishUnexpectedFailure(String jobId, WebhookDispatchRequest request, int attemptNumber,
                                         boolean attemptStarted, String error, RuntimeException cause) {
        boolean statusUpdated = false;
        try {
            if (attemptStarted) {
                completeAttempt(jobId, request, attemptNumber, "failed", null, null, error);
                statusUpdated = true;
            }
        } catch (RuntimeException persistenceError) {
            log.error("webhook_delivery_status_update_failed jobId={} attempt={} error={}",
                    jobId, attemptNumber, persistenceError.getMessage(), persistenceError);
        }
        if (!statusUpdated) {
            try {
                deliveryStore.markFailed(jobId, error);
            } catch (RuntimeException persistenceError) {
                log.error("webhook_delivery_status_update_failed jobId={} attempt={} error={}",
                        jobId, attemptNumber, persistenceError.getMessage(), persistenceError);
            }
        }
        log.error("webhook_delivery_worker_failed jobId={} eventId={} attempt={} error={}",
                jobId, request.eventId(), attemptNumber, safeError(error), cause);
    }

    private void failJob(String jobId, String error) {
        try {
            deliveryStore.markFailed(jobId, error);
        } catch (RuntimeException persistenceError) {
            log.error("webhook_delivery_status_update_failed jobId={} error={}",
                    jobId, persistenceError.getMessage(), persistenceError);
        }
    }

    private boolean schedule(String jobId, WebhookDispatchRequest request, int attemptNumber, long delayNanos) {
        try {
            ScheduledFuture<?> future = scheduler.schedule(
                    () -> dispatchSafely(jobId, request, attemptNumber),
                    Instant.now().plusNanos(Math.max(1L, delayNanos)));
            if (future == null) {
                failJob(jobId, "Delivery could not be scheduled");
                return false;
            }
            return true;
        } catch (RejectedExecutionException ex) {
            failJob(jobId, "Delivery scheduler is unavailable");
            log.error("webhook_delivery_schedule_failed jobId={} attempt={} error={}",
                    jobId, attemptNumber, ex.getMessage(), ex);
            return false;
        } catch (RuntimeException ex) {
            failJob(jobId, "Delivery scheduler is unavailable");
            log.error("webhook_delivery_schedule_failed jobId={} attempt={} error={}",
                    jobId, attemptNumber, ex.getMessage(), ex);
            return false;
        }
    }

    private void dispatchSafely(String jobId, WebhookDispatchRequest request, int attemptNumber) {
        try {
            dispatch(jobId, request, attemptNumber);
        } catch (RuntimeException ex) {
            failJob(jobId, ex.getMessage());
            log.error("webhook_delivery_dispatch_failed jobId={} eventId={} attempt={} error={}",
                    jobId, request.eventId(), attemptNumber, safeError(ex.getMessage()), ex);
        }
    }

    private boolean isRetryable(int statusCode) {
        return statusCode == 429 || statusCode >= 500;
    }

    private boolean isInterrupted(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InterruptedException) {
                return true;
            }
        }
        return Thread.currentThread().isInterrupted();
    }

    private String host(String destinationUrl) {
        try {
            return URI.create(destinationUrl).getHost();
        } catch (IllegalArgumentException ex) {
            return "invalid";
        }
    }

    private String safeError(String error) {
        return error == null ? "" : error.replace('\n', ' ').replace('\r', ' ');
    }
}
