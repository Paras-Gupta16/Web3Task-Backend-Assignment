package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.repository.DeliveryRecordRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeliveryStoreTest {

    @Test
    void savesAndFindsDeliveryByJobId() {
        DeliveryRecordRepository repository = mock(DeliveryRecordRepository.class);
        DeliveryStore store = new DeliveryStore(repository);
        DeliveryRecord record = new DeliveryRecord(
                "job-1", "https://example.com/hook", "event-1", Map.of());
        when(repository.findById("job-1")).thenReturn(Optional.of(record));

        store.save(record);
        Optional<DeliveryRecord> found = store.find("job-1");

        assertTrue(found.isPresent());
        assertEquals("job-1", found.orElseThrow().getJobId());
        verify(repository).save(record);
    }

    @Test
    void returnsEmptyForUnknownJobId() {
        DeliveryRecordRepository repository = mock(DeliveryRecordRepository.class);
        DeliveryStore store = new DeliveryStore(repository);
        when(repository.findById("unknown")).thenReturn(Optional.empty());

        assertFalse(store.find("unknown").isPresent());
    }

    @Test
    void recordsEachAttemptAndItsResponse() {
        DeliveryRecordRepository repository = mock(DeliveryRecordRepository.class);
        DeliveryStore store = new DeliveryStore(repository);
        DeliveryRecord record = new DeliveryRecord(
                "job-1", "https://example.com/hook", "event-1", Map.of());
        when(repository.findById("job-1")).thenReturn(Optional.of(record));

        store.beginAttempt("job-1", 1);
        store.completeAttempt("job-1", 1, "retrying", 500, "error body", "server error");

        assertEquals(1, record.getAttempts().size());
        assertEquals(500, record.getAttempts().get(0).getResponseCode());
        assertEquals("server error", record.getAttempts().get(0).getErrorMessage());
        assertTrue(record.getAttempts().get(0).getStartedAt() != null);
        assertTrue(record.getAttempts().get(0).getCompletedAt() != null);
        verify(repository, org.mockito.Mockito.times(2)).save(record);
    }
}
