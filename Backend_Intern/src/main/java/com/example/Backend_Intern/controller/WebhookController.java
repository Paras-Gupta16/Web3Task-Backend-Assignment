package com.example.Backend_Intern.controller;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.model.WebhookDispatchRequest;
import com.example.Backend_Intern.model.WebhookDispatchResponse;
import com.example.Backend_Intern.service.DeliveryStore;
import com.example.Backend_Intern.service.WebhookWorker;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {
    private final WebhookWorker worker;
    private final DeliveryStore deliveryStore;

    public WebhookController(WebhookWorker worker, DeliveryStore deliveryStore) {
        this.worker = worker;
        this.deliveryStore = deliveryStore;
    }

    @PostMapping("/dispatch")
    public ResponseEntity<?> dispatch(@RequestBody(required = false) WebhookDispatchRequest request) {
        if (request == null
                || request.destinationUrl() == null
                || request.destinationUrl().isBlank()
                || request.eventId() == null
                || request.eventId().isBlank()
                || request.payload() == null) {
            return ResponseEntity.badRequest().body(
                    new ErrorResponse("destinationUrl, eventId and payload are required"));
        }

        try {
            URI uri = URI.create(request.destinationUrl());
            if (!uri.isAbsolute()
                    || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                return ResponseEntity.badRequest().body(
                        new ErrorResponse("destinationUrl must be a valid HTTP or HTTPS URL"));
            }
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(
                    new ErrorResponse("destinationUrl must be a valid HTTP or HTTPS URL"));
        }

        String jobId = UUID.randomUUID().toString();
        DeliveryRecord record = new DeliveryRecord(jobId, request.destinationUrl(), request.eventId());
        deliveryStore.save(record);
        worker.deliver(record, request);
        return ResponseEntity.accepted().body(new WebhookDispatchResponse(jobId, "queued"));
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<?> getStatus(@PathVariable String jobId) {
        return deliveryStore.find(jobId)
                .<ResponseEntity<?>>map(record -> ResponseEntity.ok(record))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new ErrorResponse("Delivery job not found")));
    }

    private record ErrorResponse(String error) {
    }
}
