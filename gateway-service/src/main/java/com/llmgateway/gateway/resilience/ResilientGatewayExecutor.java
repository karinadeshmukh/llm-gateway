package com.llmgateway.gateway.resilience;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.gateway.config.GatewayProperties;
import com.llmgateway.gateway.exception.ProviderException;
import com.llmgateway.gateway.exception.UnsupportedModelException;
import com.llmgateway.gateway.provider.LlmProvider;
import com.llmgateway.gateway.provider.ProviderRouter;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.reactor.bulkhead.operator.BulkheadOperator;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ResilientGatewayExecutor {

    private static final Logger log = LoggerFactory.getLogger(ResilientGatewayExecutor.class);

    private final ProviderRouter providerRouter;
    private final FallbackPolicy fallbackPolicy;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final BulkheadRegistry bulkheadRegistry;
    private final Duration providerTimeout;

    public ResilientGatewayExecutor(ProviderRouter providerRouter,
                                    FallbackPolicy fallbackPolicy,
                                    GatewayProperties properties) {
        this.providerRouter = providerRouter;
        this.fallbackPolicy = fallbackPolicy;

        var res = properties.resilience();
        long timeoutMs = res != null && res.providerTimeoutMs() > 0 ? res.providerTimeoutMs() : 10_000L;
        int maxAttempts = res != null && res.retryMaxAttempts() > 0 ? res.retryMaxAttempts() : 2;
        int maxConcurrent = res != null && res.tenantMaxConcurrentCalls() > 0 ? res.tenantMaxConcurrentCalls() : 20;
        this.providerTimeout = Duration.ofMillis(timeoutMs);

        this.circuitBreakerRegistry = CircuitBreakerRegistry.of(
                CircuitBreakerConfig.custom()
                        .failureRateThreshold(50f)
                        .slidingWindowSize(10)
                        .minimumNumberOfCalls(4)
                        .waitDurationInOpenState(Duration.ofSeconds(10))
                        .permittedNumberOfCallsInHalfOpenState(2)
                        .recordException(ResilientGatewayExecutor::isTransientFailure)
                        .build()
        );

        this.retryRegistry = RetryRegistry.of(
                RetryConfig.custom()
                        .maxAttempts(maxAttempts)
                        .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(50), 2.0, 0.5))
                        .retryOnException(ResilientGatewayExecutor::isTransientFailure)
                        .build()
        );

        this.bulkheadRegistry = BulkheadRegistry.of(
                BulkheadConfig.custom()
                        .maxConcurrentCalls(maxConcurrent)
                        .maxWaitDuration(Duration.ZERO)
                        .build()
        );
    }

    public static boolean isTransientFailure(Throwable ex) {
        if (ex instanceof UnsupportedModelException || ex instanceof IllegalArgumentException) {
            return false;
        }
        if (ex instanceof BulkheadFullException) {
            return false;
        }
        if (ex instanceof WebClientResponseException wcre) {
            return wcre.getStatusCode().is5xxServerError();
        }
        if (ex instanceof ProviderException && ex.getCause() instanceof WebClientResponseException wcre) {
            return wcre.getStatusCode().is5xxServerError();
        }
        return ex instanceof ProviderException || ex instanceof IOException || ex instanceof TimeoutException;
    }

    public Mono<ChatExecutionResult> executeChat(UUID tenantId, ChatCompletionRequest request) {
        List<String> candidates = fallbackPolicy.candidateModels(request.model());
        Bulkhead bulkhead = bulkheadRegistry.bulkhead("tenant-" + tenantId);

        // Validate primary model exists if no fallback chain is configured
        if (candidates.size() == 1) {
            providerRouter.resolve(candidates.getFirst());
        }

        return tryChatCandidate(candidates, 0, request, bulkhead)
                .onErrorResume(ex -> {
                    if (ex instanceof BulkheadFullException) {
                        return Mono.error(ex);
                    }
                    log.error("All fallback candidates failed for model {}: {}", request.model(), ex.getMessage());
                    return Mono.just(new ChatExecutionResult(
                            fallbackPolicy.degradedResponse(request.model()),
                            "degraded",
                            "degraded-fallback",
                            true,
                            true
                    ));
                });
    }

    private Mono<ChatExecutionResult> tryChatCandidate(List<String> candidates,
                                                       int idx,
                                                       ChatCompletionRequest originalReq,
                                                       Bulkhead bulkhead) {
        if (idx >= candidates.size()) {
            return Mono.error(new ProviderException("Exhausted all fallback models"));
        }

        String candidateModel = candidates.get(idx);
        boolean isFallback = idx > 0;
        LlmProvider provider;
        try {
            provider = providerRouter.resolve(candidateModel);
        } catch (UnsupportedModelException ex) {
            return tryChatCandidate(candidates, idx + 1, originalReq, bulkhead);
        }

        ChatCompletionRequest req = new ChatCompletionRequest(
                candidateModel, originalReq.messages(), originalReq.temperature(),
                originalReq.maxTokens(), false, originalReq.user()
        );
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("provider-" + provider.name());
        Retry retry = retryRegistry.retry("provider-" + provider.name());

        return provider.chatCompletion(req)
                .timeout(providerTimeout)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(CircuitBreakerOperator.of(cb))
                .transformDeferred(BulkheadOperator.of(bulkhead))
                .map(resp -> new ChatExecutionResult(resp, provider.name(), candidateModel, isFallback, false))
                .onErrorResume(ex -> {
                    if (ex instanceof BulkheadFullException) {
                        return Mono.error(ex);
                    }
                    log.warn("Candidate model '{}' (provider={}) failed: {}. Trying next fallback.",
                            candidateModel, provider.name(), ex.getMessage());
                    return tryChatCandidate(candidates, idx + 1, originalReq, bulkhead);
                });
    }

    public Flux<ServerSentEvent<String>> executeStream(UUID tenantId, ChatCompletionRequest request) {
        List<String> candidates = fallbackPolicy.candidateModels(request.model());
        Bulkhead bulkhead = bulkheadRegistry.bulkhead("tenant-" + tenantId);
        return tryStreamCandidate(candidates, 0, request, bulkhead);
    }

    private Flux<ServerSentEvent<String>> tryStreamCandidate(List<String> candidates,
                                                             int idx,
                                                             ChatCompletionRequest originalReq,
                                                             Bulkhead bulkhead) {
        if (idx >= candidates.size()) {
            return Flux.just(
                    ServerSentEvent.builder("{\"error\":{\"message\":\"All upstream streaming providers unavailable\",\"type\":\"server_error\"}}").build(),
                    ServerSentEvent.builder("[DONE]").build()
            );
        }

        String candidateModel = candidates.get(idx);
        LlmProvider provider;
        try {
            provider = providerRouter.resolve(candidateModel);
        } catch (UnsupportedModelException ex) {
            return tryStreamCandidate(candidates, idx + 1, originalReq, bulkhead);
        }

        ChatCompletionRequest req = new ChatCompletionRequest(
                candidateModel, originalReq.messages(), originalReq.temperature(),
                originalReq.maxTokens(), true, originalReq.user()
        );
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("provider-" + provider.name());
        AtomicBoolean emittedAnyChunk = new AtomicBoolean(false);

        return provider.streamChatCompletion(req)
                .timeout(providerTimeout)
                .transformDeferred(CircuitBreakerOperator.of(cb))
                .transformDeferred(BulkheadOperator.of(bulkhead))
                .doOnNext(sse -> emittedAnyChunk.set(true))
                .onErrorResume(ex -> {
                    if (!emittedAnyChunk.get() && !(ex instanceof BulkheadFullException)) {
                        log.warn("Stream failed before first chunk on '{}' ({}). Falling back.",
                                candidateModel, ex.getMessage());
                        return tryStreamCandidate(candidates, idx + 1, originalReq, bulkhead);
                    }
                    log.warn("Stream interrupted mid-flight on '{}': {}", candidateModel, ex.getMessage());
                    return Flux.just(
                            ServerSentEvent.builder("{\"error\":{\"message\":\"Stream interrupted midway: "
                                    + sanitize(ex.getMessage()) + "\",\"type\":\"stream_error\"}}").build(),
                            ServerSentEvent.builder("[DONE]").build()
                    );
                });
    }

    public Map<String, ProviderHealth> getProviderHealth() {
        return circuitBreakerRegistry.getAllCircuitBreakers().stream()
                .collect(java.util.stream.Collectors.toMap(
                        CircuitBreaker::getName,
                        cb -> new ProviderHealth(
                                cb.getState().name(),
                                cb.getMetrics().getFailureRate(),
                                cb.getMetrics().getNumberOfBufferedCalls(),
                                cb.getMetrics().getNumberOfFailedCalls()
                        )
                ));
    }

    private String sanitize(String msg) {
        return msg == null ? "unknown" : msg.replace("\"", "'").replace("\n", " ");
    }

    public record ChatExecutionResult(
            ChatCompletionResponse response,
            String provider,
            String modelServed,
            boolean fallbackUsed,
            boolean degraded
    ) {}

    public record ProviderHealth(
            String circuitState,
            float failureRatePct,
            int bufferedCalls,
            int failedCalls
    ) {}
}
