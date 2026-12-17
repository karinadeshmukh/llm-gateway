package com.llmgateway.gateway.budget;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.EmbeddingRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TokenEstimatorTest {

    private final TokenEstimator estimator = new TokenEstimator();

    @Test
    void estimatesChatTokensUsingMaxTokensWhenProvided() {
        ChatCompletionRequest req = new ChatCompletionRequest(
                "mock-gpt-4o",
                List.of(new ChatCompletionRequest.ChatMessage("user", "12345678")), // 2 tokens + 4 overhead = 6
                0.7,
                100,
                false,
                null
        );
        assertThat(estimator.estimateChatTokens(req)).isEqualTo(106);
    }

    @Test
    void usesDefaultCompletionReserveWhenMaxTokensOmitted() {
        ChatCompletionRequest req = new ChatCompletionRequest(
                "mock-gpt-4o",
                List.of(new ChatCompletionRequest.ChatMessage("user", "hi")),
                null,
                null,
                false,
                null
        );
        assertThat(estimator.estimateChatTokens(req)).isEqualTo(1 + 4 + 256);
    }

    @Test
    void estimatesEmbeddingTokens() {
        EmbeddingRequest req = new EmbeddingRequest("mock-embed", "twelve chars");
        assertThat(estimator.estimateEmbeddingTokens(req)).isEqualTo(3);
    }
}
