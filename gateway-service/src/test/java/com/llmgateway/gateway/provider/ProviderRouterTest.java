package com.llmgateway.gateway.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.gateway.config.GatewayProperties;
import com.llmgateway.gateway.exception.UnsupportedModelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProviderRouterTest {

    private ProviderRouter router;

    @BeforeEach
    void setUp() {
        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081",
                new GatewayProperties.OllamaProperties("http://localhost:11434", "llama3.2", "nomic-embed-text", 30),
                0,
                new GatewayProperties.ToggleProperties(true),
                new GatewayProperties.ToggleProperties(true),
                null,
                null
        );
        MockLlmProvider mock = new MockLlmProvider(new ObjectMapper());
        OllamaLlmProvider ollama = new OllamaLlmProvider(WebClient.builder(), props);
        router = new ProviderRouter(List.of(mock, ollama));
    }

    @Test
    void routesMockModelsToMockProvider() {
        assertThat(router.resolve("mock-gpt-4o").name()).isEqualTo("mock");
        assertThat(router.resolve("mock-embed").name()).isEqualTo("mock");
    }

    @Test
    void routesLocalModelsToOllamaProvider() {
        assertThat(router.resolve("llama3.2").name()).isEqualTo("ollama");
        assertThat(router.resolve("ollama/qwen2.5").name()).isEqualTo("ollama");
        assertThat(router.resolve("nomic-embed-text").name()).isEqualTo("ollama");
    }

    @Test
    void throwsForUnsupportedModel() {
        assertThatThrownBy(() -> router.resolve("unknown-model-xyz"))
                .isInstanceOf(UnsupportedModelException.class);
    }
}
