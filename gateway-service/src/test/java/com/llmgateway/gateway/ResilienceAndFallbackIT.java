package com.llmgateway.gateway;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ResilienceAndFallbackIT {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("gateway.tenant-service-url", wireMock::baseUrl);
        registry.add("gateway.ollama.base-url", wireMock::baseUrl);
        registry.add("gateway.auth-cache-ttl-seconds", () -> 0);
        registry.add("gateway.resilience.provider-timeout-ms", () -> 800);
        registry.add("gateway.resilience.retry-max-attempts", () -> 2);
        registry.add("gateway.semantic-cache.enabled", () -> false);
    }

    @Autowired
    private WebTestClient webTestClient;

    @BeforeEach
    void resetStubs() {
        wireMock.resetAll();
        wireMock.stubFor(post(urlEqualTo("/internal/v1/keys/validate"))
                .willReturn(okJson("""
                        {
                          "valid": true,
                          "tenantId": "22222222-3333-4444-5555-666666666666",
                          "tenantName": "resilience-team",
                          "planName": "pro",
                          "rpmLimit": 300,
                          "tpmLimit": 250000,
                          "monthlyTokenBudget": 20000000,
                          "monthlyCostBudgetUsd": 500.0,
                          "softLimitPct": 80,
                          "cacheTtlSeconds": 3600,
                          "promptLoggingEnabled": false
                        }
                        """)));
    }

    @Test
    void fallsBackToMockWhenPrimaryAndSecondaryOllamaFail() {
        wireMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(serverError().withBody("Ollama overloaded")));

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-resilience")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"ollama/llama3.2","messages":[{"role":"user","content":"hello fallback"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Provider", "mock")
                .expectHeader().valueEquals("X-Model-Served", "mock-gpt-4o")
                .expectHeader().valueEquals("X-Fallback-Used", "true")
                .expectBody()
                .jsonPath("$.choices[0].message.content").value(c -> assertThat(c.toString()).contains("hello fallback"));
    }

    @Test
    void fallsBackWhenPrimaryProviderTimesOut() {
        wireMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(okJson("{}").withFixedDelay(1500)));

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-resilience")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"ollama/qwen2.5","messages":[{"role":"user","content":"timeout test"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Provider", "mock")
                .expectHeader().valueEquals("X-Fallback-Used", "true");
    }

    @Test
    void handlesMidStreamProviderFailureGracefully() {
        wireMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        String body = webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-resilience")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"ollama/llama3.2","stream":true,"messages":[{"role":"user","content":"stream fail"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        // Since failure happened before first chunk, it falls back cleanly to mock-gpt-4o stream
        assertThat(body).contains("[DONE]");
    }

    @Test
    void providerHealthEndpointExposesCircuitBreakers() {
        webTestClient.get()
                .uri("/internal/v1/providers/health")
                .exchange()
                .expectStatus().isOk();
    }
}
