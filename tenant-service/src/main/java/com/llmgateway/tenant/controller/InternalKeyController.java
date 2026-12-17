package com.llmgateway.tenant.controller;

import com.llmgateway.tenant.dto.ApiKeyDtos.KeyValidationResponse;
import com.llmgateway.tenant.dto.ApiKeyDtos.ValidateKeyRequest;
import com.llmgateway.tenant.service.ApiKeyService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/keys")
public class InternalKeyController {

    private final ApiKeyService apiKeyService;

    public InternalKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @PostMapping("/validate")
    public KeyValidationResponse validate(@Valid @RequestBody ValidateKeyRequest request) {
        return apiKeyService.validate(request.rawKey());
    }
}
