package com.llmgateway.gateway;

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
class GatewayChatIT {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("gateway.tenant-service-url", wireMock::baseUrl);
        registry.add("gateway.ollama.base-url", wireMock::baseUrl);
        registry.add("gateway.auth-cache-ttl-seconds", () -> 0);
        registry.add("gateway.semantic-cache.enabled", () -> false);
    }

    @Autowired
    private WebTestClient webTestClient;

    @BeforeEach
    void resetStubs() {
        wireMock.resetAll();
    }

    private void stubValidKey() {
        wireMock.stubFor(post(urlEqualTo("/internal/v1/keys/validate"))
                .willReturn(okJson("""
                        {
                          "valid": true,
                          "tenantId": "11111111-2222-3333-4444-555555555555",
                          "tenantName": "acme",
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
    void rejectsMissingAuthHeaderWithOpenAiError() {
        webTestClient.post()
                .uri("/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt","messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.error.type").isEqualTo("authentication_error")
                .jsonPath("$.error.code").isEqualTo("invalid_api_key");
    }

    @Test
    void rejectsInvalidApiKey() {
        wireMock.stubFor(post(urlEqualTo("/internal/v1/keys/validate"))
                .willReturn(okJson("""
                        {"valid":false}
                        """)));

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-bad")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt","messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.error.code").isEqualTo("invalid_api_key");
    }

    @Test
    void mockChatCompletionReturnsOpenAiResponse() {
        stubValidKey();

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-valid")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","messages":[{"role":"user","content":"hello gateway"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Provider", "mock")
                .expectBody()
                .jsonPath("$.object").isEqualTo("chat.completion")
                .jsonPath("$.choices[0].message.content").value(c -> assertThat(c.toString()).contains("hello gateway"))
                .jsonPath("$.usage.total_tokens").isNumber();
    }

    @Test
    void mockStreamingChatCompletionEmitsSseEvents() {
        stubValidKey();

        String body = webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-valid")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-gpt-4o","stream":true,"messages":[{"role":"user","content":"stream me"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("chat.completion.chunk");
        assertThat(body).contains("[DONE]");
    }

    @Test
    void ollamaChatCompletionRoutesAndStripsPrefix() {
        stubValidKey();
        wireMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(matchingJsonPath("$.model", equalTo("llama3.2")))
                .willReturn(okJson("""
                        {
                          "id": "chatcmpl-ollama-1",
                          "object": "chat.completion",
                          "created": 1700000000,
                          "model": "llama3.2",
                          "choices": [
                            {"index": 0, "message": {"role": "assistant", "content": "Hi from local Ollama"}, "finish_reason": "stop"}
                          ],
                          "usage": {"prompt_tokens": 5, "completion_tokens": 6, "total_tokens": 11}
                        }
                        """)));

        webTestClient.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer sk-gw-valid")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"ollama/llama3.2","messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Provider", "ollama")
                .expectBody()
                .jsonPath("$.choices[0].message.content").isEqualTo("Hi from local Ollama");
    }

    @Test
    void mockEmbeddingsReturnsVector() {
        stubValidKey();

        webTestClient.post()
                .uri("/v1/embeddings")
                .header("Authorization", "Bearer sk-gw-valid")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"model":"mock-embed","input":"semantic cache test"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.object").isEqualTo("list")
                .jsonPath("$.data[0].embedding.length()").isEqualTo(8);
    }
}
