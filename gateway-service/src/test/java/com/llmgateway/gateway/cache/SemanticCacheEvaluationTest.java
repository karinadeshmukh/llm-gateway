package com.llmgateway.gateway.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.config.GatewayProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SemanticCacheEvaluationTest {

    private final LocalHashEmbedder embedder = new LocalHashEmbedder();

    @Test
    void respectsTemperatureAndNoCacheRules() {
        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081", null, 0, null, null, null,
                new GatewayProperties.SemanticCacheProperties(true, 0.90, 0.3, "local")
        );
        PgVectorSemanticCacheService svc = new PgVectorSemanticCacheService(
                mock(JdbcTemplate.class), embedder, new ObjectMapper(), props, Clock.systemUTC()
        );
        TenantContext tenant = new TenantContext(
                true, UUID.randomUUID(), "acme", "pro",
                100, 100_000, 1_000_000, BigDecimal.TEN, 80, 3600, false
        );

        var lowTemp = new ChatCompletionRequest("mock-gpt-4o",
                List.of(new ChatCompletionRequest.ChatMessage("user", "What is Java?")), 0.1, 100, false, null);
        var highTemp = new ChatCompletionRequest("mock-gpt-4o",
                List.of(new ChatCompletionRequest.ChatMessage("user", "What is Java?")), 0.9, 100, false, null);

        assertThat(svc.isCacheable(lowTemp, HttpHeaders.EMPTY, tenant)).isTrue();
        assertThat(svc.isCacheable(highTemp, HttpHeaders.EMPTY, tenant)).isFalse();

        HttpHeaders noCacheHeaders = new HttpHeaders();
        noCacheHeaders.add(HttpHeaders.CACHE_CONTROL, "no-cache");
        assertThat(svc.isCacheable(lowTemp, noCacheHeaders, tenant)).isFalse();
    }

    @Test
    void evaluatesHitRateAndEstimatedSavingsOnWorkload() {
        List<String> seededPrompts = List.of(
                "Explain Spring Boot dependency injection",
                "How do Redis Lua scripts prevent race conditions?",
                "What is pgvector cosine similarity?"
        );
        List<String> workload = List.of(
                "Explain Spring Boot dependency injection",
                "explain spring boot dependency injection!",
                "How do Redis Lua scripts prevent race conditions?",
                "What is pgvector cosine similarity?",
                "Write a haiku about Kubernetes",
                "Explain Spring Boot dependency injection"
        );

        List<float[]> cache = new ArrayList<>();
        for (String p : seededPrompts) {
            cache.add(embedder.embed(p));
        }

        int hits = 0;
        int tokensPerCall = 350;
        for (String q : workload) {
            float[] qVec = embedder.embed(q);
            double bestSim = cache.stream().mapToDouble(c -> cosine(qVec, c)).max().orElse(0.0);
            if (bestSim >= 0.90) {
                hits++;
            }
        }

        double hitRate = (double) hits / workload.size();
        int tokensSaved = hits * tokensPerCall;
        double estimatedSavingsUsd = (tokensSaved / 1000.0) * 0.01;

        System.out.printf("Semantic Cache Evaluation -> queries=%d hits=%d hitRate=%.1f%% tokensSaved=%d estSavings=$%.4f%n",
                workload.size(), hits, hitRate * 100, tokensSaved, estimatedSavingsUsd);

        assertThat(hits).isEqualTo(5);
        assertThat(hitRate).isGreaterThan(0.80);
    }

    private double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) dot += a[i] * b[i];
        return dot; // vectors are already L2-normalized
    }
}
