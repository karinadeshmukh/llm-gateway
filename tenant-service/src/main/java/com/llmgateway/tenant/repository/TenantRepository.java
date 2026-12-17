package com.llmgateway.tenant.repository;

import com.llmgateway.tenant.domain.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    boolean existsByName(String name);

    @Query("SELECT t FROM Tenant t JOIN FETCH t.plan WHERE t.id = :id")
    Optional<Tenant> findByIdWithPlan(UUID id);

    @Query("SELECT t FROM Tenant t JOIN FETCH t.plan ORDER BY t.createdAt DESC")
    List<Tenant> findAllWithPlan();
}
