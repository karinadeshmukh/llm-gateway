package com.llmgateway.gateway.controller;

import com.llmgateway.gateway.resilience.ResilientGatewayExecutor;
import com.llmgateway.gateway.resilience.ResilientGatewayExecutor.ProviderHealth;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/internal/v1/providers")
public class ProviderHealthController {

    private final ResilientGatewayExecutor executor;

    public ProviderHealthController(ResilientGatewayExecutor executor) {
        this.executor = executor;
    }

    @GetMapping("/health")
    public Map<String, ProviderHealth> health() {
        return executor.getProviderHealth();
    }
}
