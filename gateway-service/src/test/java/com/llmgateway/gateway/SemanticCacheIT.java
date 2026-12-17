package com.llmgateway.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SemanticCacheIT {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("gateway.tenant-service-url", wireMock::baseUrl);
        registry.add("gateway.auth-cache-ttl-seconds", () -> 0);
    }

    @Autowired
    private WebTestClient webTestClient;

    private UUID tenantA;
    private UUID tenantB;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();
    }

    private void stubTenant(String apiKey, UUID tenantId, String name) {
        wireMock.stubFor(post(urlEqualTo("/internal/v1/keys/validate"))
                .withRequestBody(matchingJsonPath("$.rawKey", equalTo(apiKey)))
                .willReturn(okJson("""
                        {
                          "valid": true,
                          "tenantId": "%s",
                          "tenantName": "%s",
                          "planName": "pro",
                          "rpmLimit": 300,
                          "tpmLimit": 250000,
                          "monthlyTokenBudget": 20000000,
                          "monthlyCostBudgetUsd": 500.0,
                          "softLimitPct": 80,
                          "cacheTtlSeconds": 3600,
                          "promptLoggingEnabled": false
                        }
                        """.formatted(tenantId, name))));
    }

    @Test
    void cachesSimilarPromptsPerTenantAndSupportsBypassAndInvalidation() {
        stubTenant("sk-gw-tenant-a", tenantA, "tenant-a");
        stubTenant("sk-gw-tenant-b", tenantB, "tenant-b");

        // 1. First call -> MISS
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "MISS");

        // 2. Slightly varied prompt -> HIT
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"what is spring cloud gateway"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "HIT");

        // 3. Different tenant with identical prompt -> MISS (tenant isolation)
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-b")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "MISS");

        // 4. High temperature -> BYPASS
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.9,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "BYPASS");

        // 5. no-cache header -> BYPASS
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "BYPASS");

        // 6. Invalidate tenant A cache -> next call is MISS
        webTestClient.delete()
                .uri("/v1/cache")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.deletedEntries").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(1));

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Cache", "MISS");

        // 7. Stats endpoint returns hits & savings
        webTestClient.get()
                .uri("/v1/cache/stats")
                .header("Authorization", "Bearer sk-gw-tenant-a")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.hits").value(v -> assertThat(((Number) v).longValue()).isGreaterThanOrEqualTo(1L));
    }
}
