package com.llmgateway.common.openai;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record EmbeddingResponse(
        String object,
        List<EmbeddingData> data,
        String model,
        EmbeddingUsage usage
) {
    public record EmbeddingData(
            String object,
            int index,
            List<Double> embedding
    ) {}

    public record EmbeddingUsage(
            @JsonProperty("prompt_tokens") int promptTokens,
            @JsonProperty("total_tokens") int totalTokens
    ) {}
}
