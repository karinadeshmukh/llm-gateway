package com.llmgateway.gateway.provider;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.common.openai.*;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Deterministic in-process provider for local testing and CI without external LLM dependencies.
 * Handles any model prefixed with "mock-".
 */
@Component
public class MockLlmProvider implements LlmProvider {

    private final ObjectMapper objectMapper;

    public MockLlmProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public boolean supports(String model) {
        return model != null && model.startsWith("mock-");
    }

    @Override
    public Mono<ChatCompletionResponse> chatCompletion(ChatCompletionRequest request) {
        String lastUserMsg = extractLastMessage(request);
        String reply = "[mock:" + request.model() + "] Echo: " + lastUserMsg;
        int promptTokens = Math.max(4, lastUserMsg.length() / 4);
        int completionTokens = Math.max(4, reply.length() / 4);

        ChatCompletionResponse response = new ChatCompletionResponse(
                "chatcmpl-" + UUID.randomUUID().toString().substring(0, 8),
                "chat.completion",
                Instant.now().getEpochSecond(),
                request.model(),
                List.of(new ChatCompletionResponse.Choice(
                        0,
                        new ChatCompletionRequest.ChatMessage("assistant", reply),
                        "stop"
                )),
                new ChatCompletionResponse.Usage(promptTokens, completionTokens, promptTokens + completionTokens)
        );
        return Mono.just(response);
    }

    @Override
    public Flux<ServerSentEvent<String>> streamChatCompletion(ChatCompletionRequest request) {
        String id = "chatcmpl-" + UUID.randomUUID().toString().substring(0, 8);
        long created = Instant.now().getEpochSecond();
        String lastUserMsg = extractLastMessage(request);
        List<String> tokens = List.of("[mock:", request.model(), "] ", "Echo: ", lastUserMsg);

        Flux<ServerSentEvent<String>> chunks = Flux.fromIterable(tokens)
                .index()
                .delayElements(Duration.ofMillis(10))
                .map(tuple -> {
                    boolean first = tuple.getT1() == 0;
                    ChatCompletionChunk chunk = new ChatCompletionChunk(
                            id,
                            "chat.completion.chunk",
                            created,
                            request.model(),
                            List.of(new ChatCompletionChunk.ChunkChoice(
                                    0,
                                    new ChatCompletionChunk.Delta(first ? "assistant" : null, tuple.getT2()),
                                    null
                            ))
                    );
                    return toSse(chunk);
                });

        ChatCompletionChunk stopChunk = new ChatCompletionChunk(
                id,
                "chat.completion.chunk",
                created,
                request.model(),
                List.of(new ChatCompletionChunk.ChunkChoice(
                        0,
                        new ChatCompletionChunk.Delta(null, null),
                        "stop"
                ))
        );

        return chunks
                .concatWithValues(toSse(stopChunk))
                .concatWithValues(ServerSentEvent.builder("[DONE]").build());
    }

    @Override
    public Mono<EmbeddingResponse> embeddings(EmbeddingRequest request) {
        String input = request.input() == null ? "" : request.input();
        // Deterministic 8-dim unit-ish vector for testing
        List<Double> vector = List.of(0.12, -0.34, 0.56, 0.78, -0.11, 0.22, -0.45, 0.67);
        int tokens = Math.max(1, input.length() / 4);
        return Mono.just(new EmbeddingResponse(
                "list",
                List.of(new EmbeddingResponse.EmbeddingData("embedding", 0, vector)),
                request.model(),
                new EmbeddingResponse.EmbeddingUsage(tokens, tokens)
        ));
    }

    private ServerSentEvent<String> toSse(ChatCompletionChunk chunk) {
        try {
            return ServerSentEvent.builder(objectMapper.writeValueAsString(chunk)).build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize SSE chunk", e);
        }
    }

    private String extractLastMessage(ChatCompletionRequest request) {
        if (request.messages() == null || request.messages().isEmpty()) {
            return "";
        }
        return request.messages().getLast().content();
    }
}
