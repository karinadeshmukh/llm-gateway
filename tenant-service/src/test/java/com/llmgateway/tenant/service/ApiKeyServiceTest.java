package com.llmgateway.tenant.service;

import com.llmgateway.common.security.ApiKeyHasher;
import com.llmgateway.tenant.domain.*;
import com.llmgateway.tenant.dto.ApiKeyDtos.ApiKeyCreatedResponse;
import com.llmgateway.tenant.dto.ApiKeyDtos.CreateApiKeyRequest;
import com.llmgateway.tenant.dto.ApiKeyDtos.KeyValidationResponse;
import com.llmgateway.tenant.repository.ApiKeyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApiKeyServiceTest {

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private TenantService tenantService;

    private final Instant fixedNow = Instant.parse("2026-12-01T10:00:00Z");
    private ApiKeyService apiKeyService;
    private Plan plan;
    private Tenant activeTenant;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(fixedNow, ZoneOffset.UTC);
        apiKeyService = new ApiKeyService(apiKeyRepository, tenantService, clock);
        plan = new Plan("starter", 60, 40000, 1_000_000L, new BigDecimal("25.0000"), 80, 3600);
        activeTenant = new Tenant("acme", plan, false, null);
    }

    @Test
    void createKeyStoresHashOnlyAndReturnsRawKeyOnce() {
        when(tenantService.findEntity(activeTenant.getId())).thenReturn(activeTenant);
        when(apiKeyRepository.save(any(ApiKey.class))).thenAnswer(inv -> inv.getArgument(0));

        ApiKeyCreatedResponse response = apiKeyService.create(
                activeTenant.getId(),
                new CreateApiKeyRequest("prod-key", fixedNow.plusSeconds(3600))
        );

        ArgumentCaptor<ApiKey> captor = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepository).save(captor.capture());
        ApiKey saved = captor.getValue();

        assertThat(response.rawKey()).startsWith(ApiKeyHasher.KEY_PREFIX);
        assertThat(saved.getKeyHash()).isEqualTo(ApiKeyHasher.sha256Hex(response.rawKey()));
        assertThat(saved.getKeyHash()).isNotEqualTo(response.rawKey());
        assertThat(saved.getKeyPrefix()).isEqualTo(ApiKeyHasher.extractPrefix(response.rawKey()));
    }

    @Test
    void rotateRevokesOldKeyAndIssuesNewOne() {
        String oldRaw = ApiKeyHasher.generateRawKey();
        ApiKey oldKey = new ApiKey(activeTenant, "ci-key", ApiKeyHasher.extractPrefix(oldRaw),
                ApiKeyHasher.sha256Hex(oldRaw), null);

        when(apiKeyRepository.findByIdAndTenantId(oldKey.getId(), activeTenant.getId()))
                .thenReturn(Optional.of(oldKey));
        when(apiKeyRepository.save(any(ApiKey.class))).thenAnswer(inv -> inv.getArgument(0));

        ApiKeyCreatedResponse rotated = apiKeyService.rotate(activeTenant.getId(), oldKey.getId());

        assertThat(oldKey.getStatus()).isEqualTo(ApiKeyStatus.REVOKED);
        assertThat(oldKey.getRevokedAt()).isEqualTo(fixedNow);
        assertThat(rotated.rawKey()).isNotEqualTo(oldRaw);
        assertThat(rotated.name()).isEqualTo("ci-key");
    }

    @Test
    void validateRejectsExpiredKey() {
        String raw = ApiKeyHasher.generateRawKey();
        String hash = ApiKeyHasher.sha256Hex(raw);
        ApiKey expiredKey = new ApiKey(activeTenant, "old", ApiKeyHasher.extractPrefix(raw),
                hash, fixedNow.minusSeconds(10));

        when(apiKeyRepository.findByKeyHashWithTenantAndPlan(hash)).thenReturn(Optional.of(expiredKey));

        KeyValidationResponse result = apiKeyService.validate(raw);

        assertThat(result.valid()).isFalse();
        verify(apiKeyRepository, never()).save(any());
    }

    @Test
    void validateRejectsSuspendedTenant() {
        activeTenant.setStatus(TenantStatus.SUSPENDED);
        String raw = ApiKeyHasher.generateRawKey();
        String hash = ApiKeyHasher.sha256Hex(raw);
        ApiKey key = new ApiKey(activeTenant, "k", ApiKeyHasher.extractPrefix(raw), hash, null);

        when(apiKeyRepository.findByKeyHashWithTenantAndPlan(hash)).thenReturn(Optional.of(key));

        KeyValidationResponse result = apiKeyService.validate(raw);

        assertThat(result.valid()).isFalse();
    }
}
