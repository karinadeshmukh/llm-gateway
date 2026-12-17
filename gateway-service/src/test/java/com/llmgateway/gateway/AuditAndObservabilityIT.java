package com.llmgateway.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
class AuditAndObservabilityIT {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("gateway.tenant-service-url", wireMock::baseUrl);
        registry.add("gateway.auth-cache-ttl-seconds", () -> 0);
        registry.add("gateway.semantic-cache.enabled", () -> false);
    }

    @Autowired
    private WebTestClient webTestClient;

    @BeforeEach
    void reset() {
        wireMock.resetAll();
    }

    private void stubTenant(String apiKey, UUID tenantId, boolean promptLoggingEnabled) {
        wireMock.stubFor(post(urlEqualTo("/internal/v1/keys/validate"))
                .withRequestBody(matchingJsonPath("$.rawKey", equalTo(apiKey)))
                .willReturn(okJson("""
                        {
                          "valid": true,
                          "tenantId": "%s",
                          "tenantName": "audit-team",
                          "planName": "pro",
                          "rpmLimit": 300,
                          "tpmLimit": 250000,
                          "monthlyTokenBudget": 20000000,
                          "monthlyCostBudgetUsd": 500.0,
                          "softLimitPct": 80,
                          "cacheTtlSeconds": 3600,
                          "promptLoggingEnabled": %s
                        }
                        """.formatted(tenantId, promptLoggingEnabled))));
    }

    @Test
    void propagatesCorrelationIdExposesPrometheusAndRedactsOptInAuditPrompts() {
        UUID tenantNoLog = UUID.randomUUID();
        UUID tenantWithLog = UUID.randomUUID();
        stubTenant("sk-gw-nolog", tenantNoLog, false);
        stubTenant("sk-gw-withlog", tenantWithLog, true);

        // 1. Default tenant (promptLoggingEnabled=false) -> raw prompt NOT stored
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-nolog")
                .header("X-Correlation-Id", "corr-nolog-123")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","messages":[{"role":"user","content":"secret prompt"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Correlation-Id", "corr-nolog-123");

        webTestClient.get()
                .uri("/v1/audit-logs?limit=5")
                .header("Authorization", "Bearer sk-gw-nolog")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].correlationId").isEqualTo("corr-nolog-123")
                .jsonPath("$[0].redactedPrompt").doesNotExist();

        // 2. Opt-in tenant (promptLoggingEnabled=true) -> PII redacted before storage
        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-withlog")
                .header("X-Correlation-Id", "corr-log-456")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","messages":[{"role":"user","content":"Email bob@acme.com or call 415-555-0199"}]}
                        """)
                .exchange()
                .expectStatus().isOk();

        String logsBody = webTestClient.get()
                .uri("/v1/audit-logs?limit=5")
                .header("Authorization", "Bearer sk-gw-withlog")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(logsBody).contains("[REDACTED_EMAIL]").contains("[REDACTED_PHONE]");
        assertThat(logsBody).doesNotContain("bob@acme.com").doesNotContain("415-555-0199");

        // 3. Prometheus endpoint exposes custom gateway metrics
        String prom = webTestClient.get()
                .uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(prom).contains("llm_gateway_requests_total");
        assertThat(prom).contains("llm_gateway_request_latency_seconds");
    }
}
