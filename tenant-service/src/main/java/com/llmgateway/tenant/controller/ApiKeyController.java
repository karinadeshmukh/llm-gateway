package com.llmgateway.tenant.controller;

import com.llmgateway.tenant.dto.ApiKeyDtos.ApiKeyCreatedResponse;
import com.llmgateway.tenant.dto.ApiKeyDtos.ApiKeyResponse;
import com.llmgateway.tenant.dto.ApiKeyDtos.CreateApiKeyRequest;
import com.llmgateway.tenant.service.ApiKeyService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants/{tenantId}/keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    public ApiKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiKeyCreatedResponse create(@PathVariable UUID tenantId,
                                        @Valid @RequestBody CreateApiKeyRequest request) {
        return apiKeyService.create(tenantId, request);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public List<ApiKeyResponse> list(@PathVariable UUID tenantId) {
        return apiKeyService.listByTenant(tenantId);
    }

    @PostMapping("/{keyId}/rotate")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiKeyCreatedResponse rotate(@PathVariable UUID tenantId, @PathVariable UUID keyId) {
        return apiKeyService.rotate(tenantId, keyId);
    }

    @DeleteMapping("/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void revoke(@PathVariable UUID tenantId, @PathVariable UUID keyId) {
        apiKeyService.revoke(tenantId, keyId);
    }
}
