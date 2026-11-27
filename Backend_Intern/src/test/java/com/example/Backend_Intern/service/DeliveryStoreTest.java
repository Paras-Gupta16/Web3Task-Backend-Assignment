package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.DeliveryRecord;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryStoreTest {

    @Test
    void savesAndFindsDeliveryByJobId() {
        DeliveryStore store = new DeliveryStore();
        DeliveryRecord record = new DeliveryRecord("job-1", "https://example.com/hook", "event-1");

        store.save(record);
        Optional<DeliveryRecord> found = store.find("job-1");

        assertTrue(found.isPresent());
        assertEquals("job-1", found.orElseThrow().getJobId());
    }

    @Test
    void returnsEmptyForUnknownJobId() {
        DeliveryStore store = new DeliveryStore();

        assertFalse(store.find("unknown").isPresent());
    }
}
