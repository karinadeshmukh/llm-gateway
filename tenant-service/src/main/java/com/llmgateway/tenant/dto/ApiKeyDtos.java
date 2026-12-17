package com.llmgateway.tenant.dto;

import com.llmgateway.tenant.domain.ApiKeyStatus;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class ApiKeyDtos {

    private ApiKeyDtos() {}

    public record CreateApiKeyRequest(
            @NotBlank @Size(max = 120) String name,
            @Future Instant expiresAt
    ) {}

    /**
     * Returned ONLY once upon key creation or rotation. Raw key is never stored or returned again.
     */
    public record ApiKeyCreatedResponse(
            UUID id,
            UUID tenantId,
            String name,
            String keyPrefix,
            String rawKey,
            ApiKeyStatus status,
            Instant expiresAt,
            Instant createdAt
    ) {}

    public record ApiKeyResponse(
            UUID id,
            UUID tenantId,
            String name,
            String keyPrefix,
            ApiKeyStatus status,
            Instant expiresAt,
            Instant revokedAt,
            Instant lastUsedAt,
            Instant createdAt
    ) {}

    public record ValidateKeyRequest(
            @NotBlank String rawKey
    ) {}

    public record KeyValidationResponse(
            boolean valid,
            UUID tenantId,
            String tenantName,
            String planName,
            int rpmLimit,
            int tpmLimit,
            long monthlyTokenBudget,
            BigDecimal monthlyCostBudgetUsd,
            int softLimitPct,
            int cacheTtlSeconds,
            boolean promptLoggingEnabled
    ) {}
}
