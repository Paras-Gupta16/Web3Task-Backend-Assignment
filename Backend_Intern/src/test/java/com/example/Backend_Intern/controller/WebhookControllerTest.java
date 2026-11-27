package com.example.Backend_Intern.controller;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.model.WebhookDispatchRequest;
import com.example.Backend_Intern.service.DeliveryStore;
import com.example.Backend_Intern.service.PerDestinationRateLimiter;
import com.example.Backend_Intern.service.WebhookWorker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class WebhookControllerTest {

    private DeliveryStore deliveryStore;
    private WebhookController controller;

    @BeforeEach
    void setUp() {
        deliveryStore = new DeliveryStore();
        PerDestinationRateLimiter rateLimiter = new PerDestinationRateLimiter();
        WebhookWorker worker = new WebhookWorker(new RestTemplate(), rateLimiter, deliveryStore);
        controller = new WebhookController(worker, deliveryStore);
    }

    @Test
    void dispatchRejectsMissingFields() {
        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest(null, "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void dispatchRejectsInvalidUrl() {
        ResponseEntity<?> response = controller.dispatch(
                new WebhookDispatchRequest("ftp://example.com/hook", "event-1", Map.of("value", 1)));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void getStatusReturnsSavedDelivery() {
        DeliveryRecord record = new DeliveryRecord("job-123", "https://example.com/hook", "event-1");
        deliveryStore.save(record);

        ResponseEntity<?> response = controller.getStatus("job-123");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
    }

    @Test
    void getStatusReturnsNotFoundForUnknownJob() {
        ResponseEntity<?> response = controller.getStatus("missing-job");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
