package com.llmgateway.tenant.service;

import com.llmgateway.common.security.ApiKeyHasher;
import com.llmgateway.tenant.domain.*;
import com.llmgateway.tenant.dto.ApiKeyDtos.*;
import com.llmgateway.tenant.exception.ResourceNotFoundException;
import com.llmgateway.tenant.repository.ApiKeyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeyRepository;
    private final TenantService tenantService;
    private final Clock clock;

    public ApiKeyService(ApiKeyRepository apiKeyRepository, TenantService tenantService, Clock clock) {
        this.apiKeyRepository = apiKeyRepository;
        this.tenantService = tenantService;
        this.clock = clock;
    }

    @Transactional
    public ApiKeyCreatedResponse create(UUID tenantId, CreateApiKeyRequest req) {
        Tenant tenant = tenantService.findEntity(tenantId);
        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new IllegalStateException("Cannot issue API key for suspended tenant: " + tenantId);
        }
        return issueNewKey(tenant, req.name(), req.expiresAt());
    }

    @Transactional(readOnly = true)
    public List<ApiKeyResponse> listByTenant(UUID tenantId) {
        tenantService.findEntity(tenantId);
        return apiKeyRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public ApiKeyCreatedResponse rotate(UUID tenantId, UUID keyId) {
        ApiKey existing = apiKeyRepository.findByIdAndTenantId(keyId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("API key not found: " + keyId));
        if (existing.getStatus() == ApiKeyStatus.REVOKED) {
            throw new IllegalStateException("Cannot rotate a revoked API key: " + keyId);
        }

        Instant now = clock.instant();
        existing.revoke(now);
        apiKeyRepository.save(existing);

        return issueNewKey(existing.getTenant(), existing.getName(), existing.getExpiresAt());
    }

    @Transactional
    public void revoke(UUID tenantId, UUID keyId) {
        ApiKey existing = apiKeyRepository.findByIdAndTenantId(keyId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("API key not found: " + keyId));
        if (existing.getStatus() != ApiKeyStatus.REVOKED) {
            existing.revoke(clock.instant());
            apiKeyRepository.save(existing);
        }
    }

    @Transactional
    public KeyValidationResponse validate(String rawKey) {
        String keyHash = ApiKeyHasher.sha256Hex(rawKey);
        Instant now = clock.instant();

        return apiKeyRepository.findByKeyHashWithTenantAndPlan(keyHash)
                .filter(k -> ApiKeyHasher.matches(rawKey, k.getKeyHash()))
                .filter(k -> k.isUsable(now))
                .filter(k -> k.getTenant().getStatus() == TenantStatus.ACTIVE)
                .map(k -> {
                    k.setLastUsedAt(now);
                    apiKeyRepository.save(k);
                    Tenant t = k.getTenant();
                    Plan p = t.getPlan();
                    return new KeyValidationResponse(
                            true,
                            t.getId(),
                            t.getName(),
                            p.getName(),
                            p.getRpmLimit(),
                            p.getTpmLimit(),
                            p.getMonthlyTokenBudget(),
                            p.getMonthlyCostBudgetUsd(),
                            p.getSoftLimitPct(),
                            p.getCacheTtlSeconds(),
                            t.isPromptLoggingEnabled()
                    );
                })
                .orElse(new KeyValidationResponse(
                        false, null, null, null, 0, 0, 0, null, 0, 0, false
                ));
    }

    private ApiKeyCreatedResponse issueNewKey(Tenant tenant, String name, Instant expiresAt) {
        String rawKey = ApiKeyHasher.generateRawKey();
        String prefix = ApiKeyHasher.extractPrefix(rawKey);
        String hash = ApiKeyHasher.sha256Hex(rawKey);

        ApiKey saved = apiKeyRepository.save(new ApiKey(tenant, name, prefix, hash, expiresAt));
        return new ApiKeyCreatedResponse(
                saved.getId(),
                tenant.getId(),
                saved.getName(),
                saved.getKeyPrefix(),
                rawKey,
                saved.getStatus(),
                saved.getExpiresAt(),
                saved.getCreatedAt()
        );
    }

    private ApiKeyResponse toResponse(ApiKey k) {
        return new ApiKeyResponse(
                k.getId(),
                k.getTenant().getId(),
                k.getName(),
                k.getKeyPrefix(),
                k.getStatus(),
                k.getExpiresAt(),
                k.getRevokedAt(),
                k.getLastUsedAt(),
                k.getCreatedAt()
        );
    }
}
