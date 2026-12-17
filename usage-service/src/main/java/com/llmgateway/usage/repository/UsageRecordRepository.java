package com.llmgateway.usage.repository;

import com.llmgateway.usage.domain.UsageRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsageRecordRepository extends JpaRepository<UsageRecord, UUID> {

    Optional<UsageRecord> findByTenantIdAndModelAndUsageDate(UUID tenantId, String model, LocalDate usageDate);

    @Query("""
           SELECT u FROM UsageRecord u
           WHERE (:tenantId IS NULL OR u.tenantId = :tenantId)
             AND u.usageDate BETWEEN :fromDate AND :toDate
             AND (:model IS NULL OR u.model = :model)
           ORDER BY u.usageDate DESC, u.model ASC
           """)
    List<UsageRecord> search(UUID tenantId, String model, LocalDate fromDate, LocalDate toDate);
}
