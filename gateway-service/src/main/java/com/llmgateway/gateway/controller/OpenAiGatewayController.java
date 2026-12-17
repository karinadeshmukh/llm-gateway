package com.llmgateway.gateway.controller;

import com.llmgateway.common.error.ApiErrorResponse;
import com.llmgateway.common.events.UsageEvent;
import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.common.openai.EmbeddingRequest;
import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.budget.BudgetAlertService;
import com.llmgateway.gateway.budget.BudgetService;
import com.llmgateway.gateway.budget.BudgetService.BudgetReservation;
import com.llmgateway.gateway.budget.TokenEstimator;
import com.llmgateway.gateway.cache.PgVectorSemanticCacheService;
import com.llmgateway.gateway.events.UsageEventPublisher;
import com.llmgateway.gateway.observability.AuditLogService;
import com.llmgateway.gateway.observability.CorrelationIdWebFilter;
import com.llmgateway.gateway.observability.GatewayMetrics;
import com.llmgateway.gateway.provider.LlmProvider;
import com.llmgateway.gateway.provider.ProviderRouter;
import com.llmgateway.gateway.ratelimit.RateLimiterService;
import com.llmgateway.gateway.ratelimit.RateLimiterService.RateLimitDecision;
import com.llmgateway.gateway.resilience.ResilientGatewayExecutor;
import com.llmgateway.gateway.resilience.ResilientGatewayExecutor.ChatExecutionResult;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/v1")
public class OpenAiGatewayController {

    private final ProviderRouter providerRouter;
    private final TokenEstimator tokenEstimator;
    private final RateLimiterService rateLimiterService;
    private final BudgetService budgetService;
    private final BudgetAlertService budgetAlertService;
    private final UsageEventPublisher usageEventPublisher;
    private final ResilientGatewayExecutor resilientExecutor;
    private final PgVectorSemanticCacheService semanticCacheService;
    private final GatewayMetrics gatewayMetrics;
    private final AuditLogService auditLogService;

    public OpenAiGatewayController(ProviderRouter providerRouter,
                                   TokenEstimator tokenEstimator,
                                   RateLimiterService rateLimiterService,
                                   BudgetService budgetService,
                                   BudgetAlertService budgetAlertService,
                                   UsageEventPublisher usageEventPublisher,
                                   ResilientGatewayExecutor resilientExecutor,
                                   PgVectorSemanticCacheService semanticCacheService,
                                   GatewayMetrics gatewayMetrics,
                                   AuditLogService auditLogService) {
        this.providerRouter = providerRouter;
        this.tokenEstimator = tokenEstimator;
        this.rateLimiterService = rateLimiterService;
        this.budgetService = budgetService;
        this.budgetAlertService = budgetAlertService;
        this.usageEventPublisher = usageEventPublisher;
        this.resilientExecutor = resilientExecutor;
        this.semanticCacheService = semanticCacheService;
        this.gatewayMetrics = gatewayMetrics;
        this.auditLogService = auditLogService;
    }

    @PostMapping("/chat/completions")
    public Mono<ResponseEntity<Object>> chatCompletions(@RequestBody ChatCompletionRequest request, ServerWebExchange exchange) {
        if (request.messages() == null || request.messages().isEmpty()) {
            throw new IllegalArgumentException("Field 'messages' must not be empty");
        }
        TenantContext tenant = exchange.getAttribute(TenantContext.EXCHANGE_ATTRIBUTE);
        String correlationId = exchange.getAttribute(CorrelationIdWebFilter.EXCHANGE_ATTR);
        LlmProvider provider = providerRouter.resolve(request.model());
        int estimatedTokens = tokenEstimator.estimateChatTokens(request);
        boolean cacheable = semanticCacheService.isCacheable(request, exchange.getRequest().getHeaders(), tenant);

        return rateLimiterService.checkAndConsume(tenant, estimatedTokens)
                .flatMap(rl -> {
                    applyRateLimitHeaders(exchange.getResponse().getHeaders(), tenant, rl);
                    if (!rl.allowed()) {
                        gatewayMetrics.recordError(tenant.tenantName(), request.model(), "rate_limit_exceeded");
                        return Mono.just(rateLimitErrorResponse(rl));
                    }
                    if (cacheable) {
                        return semanticCacheService.lookup(tenant, request)
                                .flatMap(hitOpt -> {
                                    if (hitOpt.isPresent()) {
                                        var hit = hitOpt.get();
                                        gatewayMetrics.recordRequest(tenant.tenantName(), hit.response().model(),
                                                "cache", "CACHE_HIT", true, false, 0, 0, 1L);
                                        publishUsage(tenant, "cache", request.model(), hit.response().model(),
                                                0, 0, 0, true, false, 1L, "CACHE_HIT");
                                        return auditLogService.recordAsync(
                                                        tenant, correlationId, request.model(), hit.response().model(),
                                                        "cache", true, false, 0, 0, 0, 1L, "CACHE_HIT", request)
                                                .thenReturn(ResponseEntity.ok()
                                                        .header("X-Tenant-Id", tenant.tenantId().toString())
                                                        .header("X-Cache", "HIT")
                                                        .header("X-Cache-Similarity", String.format("%.4f", hit.similarity()))
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .body((Object) hit.response()));
                                    }
                                    return reserveAndExecuteChat(tenant, correlationId, provider, request, exchange, estimatedTokens, true);
                                });
                    }
                    return reserveAndExecuteChat(tenant, correlationId, provider, request, exchange, estimatedTokens, false);
                });
    }

    private Mono<ResponseEntity<Object>> reserveAndExecuteChat(TenantContext tenant,
                                                               String correlationId,
                                                               LlmProvider provider,
                                                               ChatCompletionRequest request,
                                                               ServerWebExchange exchange,
                                                               int estimatedTokens,
                                                               boolean cacheable) {
        return budgetService.reserve(tenant, estimatedTokens)
                .flatMap(res -> {
                    if (!res.allowed()) {
                        gatewayMetrics.recordError(tenant.tenantName(), request.model(), "insufficient_quota");
                        budgetAlertService.notifyIfThresholdCrossed(tenant, 100, res.currentUsedTokens()).subscribe();
                        return Mono.just(budgetErrorResponse(tenant));
                    }
                    applyBudgetHeaders(exchange.getResponse().getHeaders(), tenant, res);
                    if (res.usagePct() >= tenant.softLimitPct()) {
                        budgetAlertService.notifyIfThresholdCrossed(tenant, tenant.softLimitPct(), res.currentUsedTokens()).subscribe();
                    }
                    if (request.isStreaming()) {
                        return Mono.just(ResponseEntity.ok()
                                .header("X-Tenant-Id", tenant.tenantId().toString())
                                .header("X-Provider", provider.name())
                                .contentType(MediaType.TEXT_EVENT_STREAM)
                                .body((Object) executeStreaming(tenant, request, res)));
                    }
                    return executeNonStreaming(tenant, correlationId, request, res, cacheable)
                            .map(exec -> {
                                ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                                        .header("X-Tenant-Id", tenant.tenantId().toString())
                                        .header("X-Provider", exec.provider())
                                        .header("X-Model-Served", exec.modelServed())
                                        .header("X-Fallback-Used", String.valueOf(exec.fallbackUsed()))
                                        .header("X-Cache", cacheable ? "MISS" : "BYPASS");
                                if (exec.degraded()) {
                                    builder.header("X-Gateway-Degraded", "fallback-response");
                                }
                                return builder.contentType(MediaType.APPLICATION_JSON)
                                        .body((Object) exec.response());
                            });
                });
    }

    @PostMapping(value = "/embeddings", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Object>> embeddings(@RequestBody EmbeddingRequest request, ServerWebExchange exchange) {
        if (request.input() == null || request.input().isBlank()) {
            throw new IllegalArgumentException("Field 'input' must not be blank");
        }
        TenantContext tenant = exchange.getAttribute(TenantContext.EXCHANGE_ATTRIBUTE);
        LlmProvider provider = providerRouter.resolve(request.model());
        int estimatedTokens = tokenEstimator.estimateEmbeddingTokens(request);

        return rateLimiterService.checkAndConsume(tenant, estimatedTokens)
                .flatMap(rl -> {
                    applyRateLimitHeaders(exchange.getResponse().getHeaders(), tenant, rl);
                    if (!rl.allowed()) {
                        return Mono.just(rateLimitErrorResponse(rl));
                    }
                    return budgetService.reserve(tenant, estimatedTokens)
                            .flatMap(res -> {
                                if (!res.allowed()) {
                                    budgetAlertService.notifyIfThresholdCrossed(tenant, 100, res.currentUsedTokens()).subscribe();
                                    return Mono.just(budgetErrorResponse(tenant));
                                }
                                applyBudgetHeaders(exchange.getResponse().getHeaders(), tenant, res);
                                return provider.embeddings(request)
                                        .flatMap(resp -> {
                                            int actual = resp.usage() != null ? resp.usage().totalTokens() : estimatedTokens;
                                            publishUsage(tenant, provider.name(), request.model(), request.model(),
                                                    actual, 0, actual, false, false, 0L, "SUCCESS");
                                            return budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), actual)
                                                    .thenReturn(ResponseEntity.ok((Object) resp));
                                        })
                                        .onErrorResume(ex -> {
                                            publishUsage(tenant, provider.name(), request.model(), request.model(),
                                                    0, 0, 0, false, false, 0L, "ERROR");
                                            return budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), 0)
                                                    .then(Mono.error(ex));
                                        });
                            });
                });
    }

    private Mono<ChatExecutionResult> executeNonStreaming(TenantContext tenant,
                                                            String correlationId,
                                                            ChatCompletionRequest request,
                                                            BudgetReservation res,
                                                            boolean cacheable) {
        long startNs = System.nanoTime();
        return resilientExecutor.executeChat(tenant.tenantId(), request)
                .flatMap(exec -> {
                    ChatCompletionResponse resp = exec.response();
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                    int prompt = resp.usage() != null ? resp.usage().promptTokens() : 0;
                    int completion = resp.usage() != null ? resp.usage().completionTokens() : 0;
                    int actual = resp.usage() != null ? resp.usage().totalTokens() : 0;
                    String status = exec.degraded() ? "DEGRADED" : "SUCCESS";
                    gatewayMetrics.recordRequest(tenant.tenantName(), exec.modelServed(), exec.provider(),
                            status, false, exec.fallbackUsed(), prompt, completion, latencyMs);
                    publishUsage(tenant, exec.provider(), request.model(), exec.modelServed(),
                            prompt, completion, actual, false, exec.fallbackUsed(), latencyMs, status);
                    Mono<Void> cacheWrite = (cacheable && !exec.degraded())
                            ? semanticCacheService.store(tenant, request, resp).onErrorComplete()
                            : Mono.empty();
                    Mono<Void> auditWrite = auditLogService.recordAsync(
                            tenant, correlationId, request.model(), exec.modelServed(),
                            exec.provider(), false, exec.fallbackUsed(), prompt, completion, actual,
                            latencyMs, status, request);
                    return Mono.when(cacheWrite, auditWrite)
                            .then(budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), actual))
                            .thenReturn(exec);
                })
                .onErrorResume(ex -> {
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                    gatewayMetrics.recordError(tenant.tenantName(), request.model(), ex.getClass().getSimpleName());
                    publishUsage(tenant, "unknown", request.model(), request.model(),
                            0, 0, 0, false, false, latencyMs, "ERROR");
                    return auditLogService.recordAsync(
                                    tenant, correlationId, request.model(), request.model(),
                                    "unknown", false, false, 0, 0, 0, latencyMs, "ERROR", request)
                            .then(budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), 0))
                            .then(Mono.error(ex));
                });
    }

    private Flux<ServerSentEvent<String>> executeStreaming(TenantContext tenant,
                                                           ChatCompletionRequest request,
                                                           BudgetReservation res) {
        long startNs = System.nanoTime();
        AtomicInteger streamedChunks = new AtomicInteger(0);
        AtomicBoolean reconciled = new AtomicBoolean(false);

        return resilientExecutor.executeStream(tenant.tenantId(), request)
                .doOnNext(sse -> {
                    if (sse.data() != null && !"[DONE]".equals(sse.data())) {
                        streamedChunks.incrementAndGet();
                    }
                })
                .doOnComplete(() -> {
                    if (reconciled.compareAndSet(false, true)) {
                        int actual = Math.max(1, streamedChunks.get());
                        long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                        publishUsage(tenant, "stream", request.model(), request.model(),
                                0, actual, actual, false, false, latencyMs, "SUCCESS");
                        budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), actual).subscribe();
                    }
                })
                .doOnCancel(() -> {
                    if (reconciled.compareAndSet(false, true)) {
                        int actual = streamedChunks.get();
                        long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                        publishUsage(tenant, "stream", request.model(), request.model(),
                                0, actual, actual, false, false, latencyMs, "CANCELLED");
                        budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), actual).subscribe();
                    }
                })
                .doOnError(err -> {
                    if (reconciled.compareAndSet(false, true)) {
                        int actual = streamedChunks.get();
                        long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                        publishUsage(tenant, "stream", request.model(), request.model(),
                                0, actual, actual, false, false, latencyMs, "ERROR");
                        budgetService.reconcile(tenant.tenantId(), res.reservedTokens(), actual).subscribe();
                    }
                });
    }

    private void publishUsage(TenantContext tenant, String provider, String modelRequested, String modelServed,
                              int promptTokens, int completionTokens, int totalTokens,
                              boolean cacheHit, boolean fallbackUsed, long latencyMs, String status) {
        usageEventPublisher.publish(new UsageEvent(
                UUID.randomUUID(),
                tenant.tenantId(),
                tenant.tenantName(),
                provider,
                modelRequested,
                modelServed,
                promptTokens,
                completionTokens,
                totalTokens,
                cacheHit,
                fallbackUsed,
                latencyMs,
                status,
                Instant.now()
        ));
    }

    private ResponseEntity<Object> rateLimitErrorResponse(RateLimitDecision rl) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(rl.retryAfterSeconds()))
                .body(ApiErrorResponse.of(
                        "Rate limit exceeded. Retry after " + rl.retryAfterSeconds() + "s",
                        "rate_limit_error",
                        "rate_limit_exceeded"
                ));
    }

    private ResponseEntity<Object> budgetErrorResponse(TenantContext tenant) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(ApiErrorResponse.of(
                        "Monthly token budget exceeded for tenant " + tenant.tenantName(),
                        "insufficient_quota",
                        "insufficient_quota"
                ));
    }

    private void applyRateLimitHeaders(HttpHeaders headers, TenantContext tenant, RateLimitDecision rl) {
        headers.set("X-RateLimit-Limit-Requests", String.valueOf(tenant.rpmLimit()));
        headers.set("X-RateLimit-Remaining-Requests", String.valueOf(rl.remainingRequests()));
        headers.set("X-RateLimit-Limit-Tokens", String.valueOf(tenant.tpmLimit()));
        headers.set("X-RateLimit-Remaining-Tokens", String.valueOf(rl.remainingTokens()));
        if (rl.degraded()) {
            headers.set("X-Gateway-Degraded", "redis-unavailable");
        }
    }

    private void applyBudgetHeaders(HttpHeaders headers, TenantContext tenant, BudgetReservation res) {
        headers.set("X-Budget-Usage-Pct", String.valueOf(res.usagePct()));
        if (!res.degraded() && res.usagePct() >= tenant.softLimitPct()) {
            headers.set("X-Budget-Warning", "soft-limit-reached");
        }
        if (res.degraded()) {
            headers.set("X-Gateway-Degraded", "redis-unavailable");
        }
    }
}
