package com.llmgateway.tenant.dto;

import com.llmgateway.tenant.domain.TenantStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class TenantDtos {

    private TenantDtos() {}

    public record CreateTenantRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull UUID planId,
            boolean promptLoggingEnabled,
            @Size(max = 512) String alertWebhookUrl
    ) {}

    public record UpdateTenantRequest(
            @Size(max = 120) String name,
            TenantStatus status,
            UUID planId,
            Boolean promptLoggingEnabled,
            @Size(max = 512) String alertWebhookUrl
    ) {}

    public record TenantResponse(
            UUID id,
            String name,
            TenantStatus status,
            UUID planId,
            String planName,
            boolean promptLoggingEnabled,
            String alertWebhookUrl,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
