package com.llmgateway.common.openai;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatCompletionRequest(
        String model,
        List<ChatMessage> messages,
        Double temperature,
        @JsonProperty("max_tokens") Integer maxTokens,
        Boolean stream,
        String user
) {
    public boolean isStreaming() {
        return Boolean.TRUE.equals(stream);
    }

    public record ChatMessage(
            String role,
            String content
    ) {}
}
