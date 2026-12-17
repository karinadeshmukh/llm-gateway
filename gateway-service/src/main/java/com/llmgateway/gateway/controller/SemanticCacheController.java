package com.llmgateway.gateway.controller;

import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.cache.PgVectorSemanticCacheService;
import com.llmgateway.gateway.cache.PgVectorSemanticCacheService.CacheStats;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/v1/cache")
public class SemanticCacheController {

    private final PgVectorSemanticCacheService cacheService;

    public SemanticCacheController(PgVectorSemanticCacheService cacheService) {
        this.cacheService = cacheService;
    }

    @DeleteMapping
    public Mono<Map<String, Object>> invalidateMyCache(ServerWebExchange exchange) {
        TenantContext tenant = exchange.getAttribute(TenantContext.EXCHANGE_ATTRIBUTE);
        return cacheService.invalidateTenant(tenant.tenantId())
                .map(deleted -> Map.of(
                        "tenantId", tenant.tenantId(),
                        "deletedEntries", deleted
                ));
    }

    @GetMapping("/stats")
    public CacheStats stats() {
        return cacheService.getStats();
    }
}
