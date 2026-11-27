package com.example.Backend_Intern.repository;

import com.example.Backend_Intern.model.DeliveryRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;

public interface DeliveryRecordRepository extends MongoRepository<DeliveryRecord, String> {
    List<DeliveryRecord> findByStatusIn(Collection<String> statuses);
}
