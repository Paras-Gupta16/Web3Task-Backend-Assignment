package com.example.Backend_Intern.model;

import java.time.Instant;

public class DeliveryAttempt {
    private int attemptNumber;

    private String status;

    private Instant startedAt;

    private Instant completedAt;

    private Integer responseCode;

    private String responseBody;

    private String errorMessage;

    protected DeliveryAttempt() {
    }

    public DeliveryAttempt(int attemptNumber) {
        this.attemptNumber = attemptNumber;
        this.status = "delivering";
        this.startedAt = Instant.now();
    }

    public void complete(String status, Integer responseCode, String responseBody, String errorMessage) {
        this.status = status;
        this.responseCode = responseCode;
        this.responseBody = responseBody;
        this.errorMessage = errorMessage;
        this.completedAt = Instant.now();
    }

    public int getAttemptNumber() { return attemptNumber; }
    public String getStatus() { return status; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Integer getResponseCode() { return responseCode; }
    public String getResponseBody() { return responseBody; }
    public String getErrorMessage() { return errorMessage; }
}
