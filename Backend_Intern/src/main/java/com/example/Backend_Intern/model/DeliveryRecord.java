package com.example.Backend_Intern.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Document(collection = "delivery_records")
public class DeliveryRecord {
    @Id
    private String jobId;

    private String destinationUrl;

    private String eventId;

    private Map<String, Object> payload;

    @Indexed
    private String status;

    private int attemptCount;

    private Integer responseCode;
    private String responseBody;
    private String error;

    private Instant createdAt;

    private Instant updatedAt;

    private List<DeliveryAttempt> attempts = new ArrayList<>();

    protected DeliveryRecord() {
    }

    public DeliveryRecord(String jobId, String destinationUrl, String eventId, Map<String, Object> payload) {
        this.jobId = jobId;
        this.destinationUrl = destinationUrl;
        this.eventId = eventId;
        this.payload = new HashMap<>(payload);
        this.status = "queued";
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public DeliveryAttempt beginAttempt(int attemptNumber) {
        DeliveryAttempt attempt = new DeliveryAttempt(attemptNumber);
        attempts.add(attempt);
        attemptCount = attemptNumber;
        status = "delivering";
        updatedAt = Instant.now();
        return attempt;
    }

    public void completeAttempt(int attemptNumber, String attemptStatus, Integer responseCode,
                                String responseBody, String error) {
        DeliveryAttempt attempt = attempts.stream()
                .filter(item -> item.getAttemptNumber() == attemptNumber)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Delivery attempt was not started"));
        attempt.complete(attemptStatus, responseCode, responseBody, error);
        this.status = attemptStatus;
        this.responseCode = responseCode;
        this.responseBody = responseBody;
        this.error = error;
        this.updatedAt = Instant.now();
    }

    public void markFailed(String error) {
        status = "failed";
        this.error = error;
        if (!attempts.isEmpty()) {
            DeliveryAttempt latestAttempt = attempts.get(attempts.size() - 1);
            if (latestAttempt.getCompletedAt() == null) {
                latestAttempt.complete("failed", latestAttempt.getResponseCode(),
                        latestAttempt.getResponseBody(), error);
            }
        }
        updatedAt = Instant.now();
    }

    public String getJobId() { return jobId; }
    public String getDestinationUrl() { return destinationUrl; }
    public String getEventId() { return eventId; }
    public Map<String, Object> getPayload() { return payload; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Integer getResponseCode() { return responseCode; }
    public String getResponseBody() { return responseBody; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public List<DeliveryAttempt> getAttempts() { return attempts; }
}
