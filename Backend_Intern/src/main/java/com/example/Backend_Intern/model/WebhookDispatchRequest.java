package com.example.Backend_Intern.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

public record WebhookDispatchRequest(
        @JsonProperty("destinationUrl") String destinationUrl,
        @JsonProperty("eventId") String eventId,
        @JsonProperty("payload") Map<String, Object> payload
) {
}
