package com.llmgateway.gateway.resilience;

import com.llmgateway.gateway.config.GatewayProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FallbackPolicyTest {

    @Test
    void buildsOrderedCandidateChainWithoutDuplicates() {
        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081",
                new GatewayProperties.OllamaProperties("http://localhost:11434", "llama3.2", "nomic-embed-text", 30),
                15,
                new GatewayProperties.ToggleProperties(true),
                new GatewayProperties.ToggleProperties(true),
                new GatewayProperties.ResilienceProperties(20, 5000, 2,
                        Map.of("ollama/llama3.2", List.of("ollama/qwen2.5", "mock-gpt-4o"))),
                null
        );
        FallbackPolicy policy = new FallbackPolicy(props);

        assertThat(policy.candidateModels("ollama/llama3.2"))
                .containsExactly("ollama/llama3.2", "ollama/qwen2.5", "mock-gpt-4o");
        assertThat(policy.candidateModels("mock-gpt-4o"))
                .containsExactly("mock-gpt-4o");
    }

    @Test
    void buildsDegradedResponse() {
        GatewayProperties props = new GatewayProperties(
                "http://localhost:8081", null, 0, null, null, null, null
        );
        FallbackPolicy policy = new FallbackPolicy(props);
        var resp = policy.degradedResponse("ollama/llama3.2");

        assertThat(resp.model()).isEqualTo("degraded-fallback");
        assertThat(resp.choices().getFirst().message().content()).contains("temporarily degraded");
    }
}
