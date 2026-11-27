package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.DeliveryRecord;
import com.example.Backend_Intern.repository.DeliveryRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class DeliveryStore {
    private static final Logger log = LoggerFactory.getLogger(DeliveryStore.class);
    private static final List<String> ACTIVE_STATUSES = List.of("queued", "delivering", "retrying");

    private final DeliveryRecordRepository repository;

    public DeliveryStore(DeliveryRecordRepository repository) {
        this.repository = repository;
    }

    public void save(DeliveryRecord record) {
        repository.save(record);
    }

    public Optional<DeliveryRecord> find(String jobId) {
        return repository.findById(jobId);
    }

    public void beginAttempt(String jobId, int attemptNumber) {
        DeliveryRecord record = requireRecord(jobId);
        record.beginAttempt(attemptNumber);
        repository.save(record);
    }

    public void completeAttempt(String jobId, int attemptNumber, String status, Integer responseCode,
                                String responseBody, String error) {
        DeliveryRecord record = requireRecord(jobId);
        record.completeAttempt(attemptNumber, status, responseCode, responseBody, error);
        repository.save(record);
    }

    public void markFailed(String jobId, String error) {
        DeliveryRecord record = requireRecord(jobId);
        record.markFailed(error);
        repository.save(record);
    }

    public void markAbandonedDeliveriesFailed() {
        List<DeliveryRecord> abandoned = repository.findByStatusIn(ACTIVE_STATUSES);
        for (DeliveryRecord record : abandoned) {
            record.markFailed("Application restarted before delivery completed");
        }
        repository.saveAll(abandoned);
        if (!abandoned.isEmpty()) {
            log.warn("Marked {} incomplete webhook deliveries as failed after startup", abandoned.size());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverAbandonedDeliveries() {
        markAbandonedDeliveriesFailed();
    }

    private DeliveryRecord requireRecord(String jobId) {
        return repository.findById(jobId)
                .orElseThrow(() -> new IllegalStateException("Delivery job not found: " + jobId));
    }
}
