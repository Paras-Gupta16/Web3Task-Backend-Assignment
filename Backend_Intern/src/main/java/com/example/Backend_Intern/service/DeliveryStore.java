package com.example.Backend_Intern.service;

import com.example.Backend_Intern.model.DeliveryRecord;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DeliveryStore {
    private final ConcurrentHashMap<String, DeliveryRecord> records = new ConcurrentHashMap<>();

    public void save(DeliveryRecord record) {
        records.put(record.getJobId(), record);
    }

    public Optional<DeliveryRecord> find(String jobId) {
        return Optional.ofNullable(records.get(jobId));
    }
}
