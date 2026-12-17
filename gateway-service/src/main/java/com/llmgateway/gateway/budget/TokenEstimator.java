package com.llmgateway.gateway.budget;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.EmbeddingRequest;
import org.springframework.stereotype.Component;

/**
 * Lightweight pre-call token estimator (~4 chars/token + message framing overhead).
 * Used to size rate-limit and budget reservations before the provider call;
 * reconciled against actual provider usage afterward.
 */
@Component
public class TokenEstimator {

    private static final int CHARS_PER_TOKEN = 4;
    private static final int MESSAGE_OVERHEAD_TOKENS = 4;
    private static final int DEFAULT_COMPLETION_RESERVE = 256;

    public int estimateChatTokens(ChatCompletionRequest request) {
        int promptTokens = 0;
        if (request.messages() != null) {
            for (ChatCompletionRequest.ChatMessage msg : request.messages()) {
                int len = msg.content() == null ? 0 : msg.content().length();
                promptTokens += Math.max(1, (len + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN) + MESSAGE_OVERHEAD_TOKENS;
            }
        }
        int completionReserve = request.maxTokens() != null && request.maxTokens() > 0
                ? request.maxTokens()
                : DEFAULT_COMPLETION_RESERVE;
        return Math.max(1, promptTokens + completionReserve);
    }

    public int estimateEmbeddingTokens(EmbeddingRequest request) {
        int len = request.input() == null ? 0 : request.input().length();
        return Math.max(1, (len + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN);
    }
}
