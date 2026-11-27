package com.example.Backend_Intern.model;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

public class DeliveryRecord {
    private final String jobId;
    private final String destinationUrl;
    private final String eventId;
    private volatile String status;
    private volatile int attemptCount;
    private volatile Integer responseCode;
    private volatile String responseBody;
    private volatile String error;
    private volatile Instant createdAt = Instant.now();
    private volatile Instant updatedAt = createdAt;

    public DeliveryRecord(String jobId, String destinationUrl, String eventId) {
        this.jobId = jobId;
        this.destinationUrl = destinationUrl;
        this.eventId = eventId;
        this.status = "queued";
    }

    public synchronized void updateAttempt(int attemptCount, String status, Integer responseCode,
                                           String responseBody, String error) {
        this.attemptCount = attemptCount;
        this.status = status;
        this.responseCode = responseCode;
        this.responseBody = responseBody;
        this.error = error;
        this.updatedAt = Instant.now();
    }

    public String getJobId() { return jobId; }
    public String getDestinationUrl() { return destinationUrl; }
    public String getEventId() { return eventId; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Integer getResponseCode() { return responseCode; }
    public String getResponseBody() { return responseBody; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
