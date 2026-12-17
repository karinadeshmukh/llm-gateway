package com.llmgateway.gateway.provider;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.common.openai.EmbeddingRequest;
import com.llmgateway.common.openai.EmbeddingResponse;
import com.llmgateway.gateway.config.GatewayProperties;
import com.llmgateway.gateway.exception.ProviderException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Local Ollama provider using Ollama's native OpenAI-compatible /v1/* endpoints.
 */
@Component
public class OllamaLlmProvider implements LlmProvider {

    private static final Set<String> LOCAL_PREFIXES = Set.of(
            "ollama/", "llama", "qwen", "mistral", "gemma", "phi", "deepseek", "nomic-embed", "mxbai-embed", "all-minilm"
    );

    private final WebClient webClient;
    private final Duration timeout;

    public OllamaLlmProvider(WebClient.Builder webClientBuilder, GatewayProperties properties) {
        this.webClient = webClientBuilder.baseUrl(properties.ollama().baseUrl()).build();
        this.timeout = Duration.ofSeconds(properties.ollama().timeoutSeconds());
    }

    @Override
    public String name() {
        return "ollama";
    }

    @Override
    public boolean supports(String model) {
        if (model == null) {
            return false;
        }
        String lower = model.toLowerCase();
        return LOCAL_PREFIXES.stream().anyMatch(lower::startsWith);
    }

    @Override
    public Mono<ChatCompletionResponse> chatCompletion(ChatCompletionRequest request) {
        ChatCompletionRequest normalized = normalizeModel(request);
        return webClient.post()
                .uri("/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(normalized)
                .retrieve()
                .bodyToMono(ChatCompletionResponse.class)
                .timeout(timeout)
                .onErrorMap(ex -> new ProviderException("Ollama chat completion failed: " + ex.getMessage(), ex));
    }

    @Override
    public Flux<ServerSentEvent<String>> streamChatCompletion(ChatCompletionRequest request) {
        ChatCompletionRequest normalized = new ChatCompletionRequest(
                stripPrefix(request.model()),
                request.messages(),
                request.temperature(),
                request.maxTokens(),
                true,
                request.user()
        );
        return webClient.post()
                .uri("/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(normalized)
                .retrieve()
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
                .timeout(timeout)
                .onErrorMap(ex -> new ProviderException("Ollama streaming failed: " + ex.getMessage(), ex));
    }

    @Override
    public Mono<EmbeddingResponse> embeddings(EmbeddingRequest request) {
        EmbeddingRequest normalized = new EmbeddingRequest(stripPrefix(request.model()), request.input());
        return webClient.post()
                .uri("/v1/embeddings")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(normalized)
                .retrieve()
                .bodyToMono(EmbeddingResponse.class)
                .timeout(timeout)
                .onErrorMap(ex -> new ProviderException("Ollama embeddings failed: " + ex.getMessage(), ex));
    }

    private ChatCompletionRequest normalizeModel(ChatCompletionRequest req) {
        return new ChatCompletionRequest(
                stripPrefix(req.model()),
                req.messages(),
                req.temperature(),
                req.maxTokens(),
                false,
                req.user()
        );
    }

    private String stripPrefix(String model) {
        if (model != null && model.startsWith("ollama/")) {
            return model.substring("ollama/".length());
        }
        return model;
    }
}
