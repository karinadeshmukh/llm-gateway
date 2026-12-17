package com.llmgateway.tenant.repository;

import com.llmgateway.tenant.domain.ApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiKeyRepository extends JpaRepository<ApiKey, UUID> {

    List<ApiKey> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    Optional<ApiKey> findByIdAndTenantId(UUID id, UUID tenantId);

    @Query("""
           SELECT k FROM ApiKey k
           JOIN FETCH k.tenant t
           JOIN FETCH t.plan
           WHERE k.keyHash = :keyHash
           """)
    Optional<ApiKey> findByKeyHashWithTenantAndPlan(String keyHash);
}
