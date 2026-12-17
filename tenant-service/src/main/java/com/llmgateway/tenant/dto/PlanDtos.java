package com.llmgateway.tenant.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PlanDtos {

    private PlanDtos() {}

    public record CreatePlanRequest(
            @NotBlank @Size(max = 64) String name,
            @Positive int rpmLimit,
            @Positive int tpmLimit,
            @Positive long monthlyTokenBudget,
            @NotNull @DecimalMin("0.0001") BigDecimal monthlyCostBudgetUsd,
            @Min(1) @Max(100) int softLimitPct,
            @Min(0) int cacheTtlSeconds
    ) {}

    public record PlanResponse(
            UUID id,
            String name,
            int rpmLimit,
            int tpmLimit,
            long monthlyTokenBudget,
            BigDecimal monthlyCostBudgetUsd,
            int softLimitPct,
            int cacheTtlSeconds,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
