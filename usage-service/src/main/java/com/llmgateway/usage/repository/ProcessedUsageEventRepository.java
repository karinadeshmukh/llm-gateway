package com.llmgateway.usage.repository;

import com.llmgateway.usage.domain.ProcessedUsageEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProcessedUsageEventRepository extends JpaRepository<ProcessedUsageEvent, UUID> {
}
