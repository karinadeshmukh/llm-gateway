package com.llmgateway.gateway.budget;

import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.config.GatewayProperties;
import com.llmgateway.gateway.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitAndBudgetUnitTest {

    private final TenantContext tenant = new TenantContext(
            true, UUID.randomUUID(), "acme", "starter",
            60, 40_000, 1_000_000L, new BigDecimal("25.00"), 80, 3600, false
    );

    @Test
    @SuppressWarnings("unchecked")
    void rateLimiterFailsOpenWhenRedisIsDown() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyList()))
                .thenReturn(Flux.error(new RuntimeException("Connection refused")));

        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081",
                new GatewayProperties.OllamaProperties("http://localhost:11434", "llama3.2", "nomic-embed-text", 30),
                15,
                new GatewayProperties.ToggleProperties(true),
                new GatewayProperties.ToggleProperties(true),
                null,
                null
        );
        RateLimiterService service = new RateLimiterService(redis, props, Clock.systemUTC());

        StepVerifier.create(service.checkAndConsume(tenant, 100))
                .expectNextMatches(d -> d.allowed() && d.degraded())
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void budgetServiceFailsClosedWhenConfigured() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyList()))
                .thenReturn(Flux.error(new RuntimeException("Connection refused")));

        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081",
                new GatewayProperties.OllamaProperties("http://localhost:11434", "llama3.2", "nomic-embed-text", 30),
                15,
                new GatewayProperties.ToggleProperties(false),
                new GatewayProperties.ToggleProperties(false),
                null,
                null
        );
        BudgetService service = new BudgetService(redis, props, Clock.systemUTC());

        StepVerifier.create(service.reserve(tenant, 100))
                .expectNextMatches(r -> !r.allowed() && r.degraded())
                .verifyComplete();
    }
}
