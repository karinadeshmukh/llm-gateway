package com.llmgateway.gateway.auth;

import com.llmgateway.common.security.ApiKeyHasher;
import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.config.GatewayProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TenantAuthClient {

    private final WebClient webClient;
    private final long cacheTtlSeconds;
    private final Map<String, CachedEntry> cache = new ConcurrentHashMap<>();

    public TenantAuthClient(WebClient.Builder webClientBuilder, GatewayProperties properties) {
        this.webClient = webClientBuilder.baseUrl(properties.tenantServiceUrl()).build();
        this.cacheTtlSeconds = properties.authCacheTtlSeconds();
    }

    public Mono<TenantContext> validate(String rawKey) {
        String keyHash = ApiKeyHasher.sha256Hex(rawKey);
        if (cacheTtlSeconds > 0) {
            CachedEntry cached = cache.get(keyHash);
            if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
                return Mono.just(cached.context());
            }
        }

        return webClient.post()
                .uri("/internal/v1/keys/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("rawKey", rawKey))
                .retrieve()
                .bodyToMono(TenantContext.class)
                .doOnNext(ctx -> {
                    if (ctx.valid() && cacheTtlSeconds > 0) {
                        cache.put(keyHash, new CachedEntry(ctx, Instant.now().plusSeconds(cacheTtlSeconds)));
                    }
                });
    }

    private record CachedEntry(TenantContext context, Instant expiresAt) {}
}
