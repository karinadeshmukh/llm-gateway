package com.llmgateway.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "gateway")
public record GatewayProperties(
        String tenantServiceUrl,
        OllamaProperties ollama,
        long authCacheTtlSeconds,
        ToggleProperties rateLimit,
        ToggleProperties budget,
        ResilienceProperties resilience,
        SemanticCacheProperties semanticCache
) {
    public record OllamaProperties(
            String baseUrl,
            String defaultChatModel,
            String defaultEmbedModel,
            int timeoutSeconds
    ) {}

    public record ToggleProperties(
            boolean failOpen
    ) {}

    public record ResilienceProperties(
            int tenantMaxConcurrentCalls,
            long providerTimeoutMs,
            int retryMaxAttempts,
            Map<String, List<String>> fallbackChains
    ) {}

    public record SemanticCacheProperties(
            boolean enabled,
            double similarityThreshold,
            double maxTemperature,
            String embedder
    ) {}
}
