package com.llmgateway.gateway.provider;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.common.openai.EmbeddingRequest;
import com.llmgateway.common.openai.EmbeddingResponse;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface LlmProvider {

    String name();

    boolean supports(String model);

    Mono<ChatCompletionResponse> chatCompletion(ChatCompletionRequest request);

    Flux<ServerSentEvent<String>> streamChatCompletion(ChatCompletionRequest request);

    Mono<EmbeddingResponse> embeddings(EmbeddingRequest request);
}
