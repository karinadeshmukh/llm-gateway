package com.llmgateway.gateway.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.config.GatewayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Service
public class PgVectorSemanticCacheService {

    private static final Logger log = LoggerFactory.getLogger(PgVectorSemanticCacheService.class);
    private static final double ESTIMATED_USD_PER_1K_TOKENS = 0.01;

    private final JdbcTemplate jdbcTemplate;
    private final LocalHashEmbedder embedder;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final boolean enabled;
    private final double similarityThreshold;
    private final double maxTemperature;

    private final AtomicLong hits = new AtomicLong(0);
    private final AtomicLong misses = new AtomicLong(0);
    private final AtomicLong tokensSaved = new AtomicLong(0);

    public PgVectorSemanticCacheService(JdbcTemplate jdbcTemplate,
                                        LocalHashEmbedder embedder,
                                        ObjectMapper objectMapper,
                                        GatewayProperties properties,
                                        Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.embedder = embedder;
        this.objectMapper = objectMapper;
        this.clock = clock;
        var cfg = properties.semanticCache();
        this.enabled = cfg == null || cfg.enabled();
        this.similarityThreshold = cfg != null && cfg.similarityThreshold() > 0 ? cfg.similarityThreshold() : 0.90;
        this.maxTemperature = cfg != null ? cfg.maxTemperature() : 0.3;
    }

    public boolean isCacheable(ChatCompletionRequest req, HttpHeaders headers, TenantContext tenant) {
        if (!enabled || req.isStreaming() || tenant.cacheTtlSeconds() <= 0) {
            return false;
        }
        if (req.temperature() != null && req.temperature() > maxTemperature) {
            return false;
        }
        String cacheControl = headers.getFirst(HttpHeaders.CACHE_CONTROL);
        if (cacheControl != null && cacheControl.toLowerCase(Locale.ROOT).contains("no-cache")) {
            return false;
        }
        String noCache = headers.getFirst("X-No-Cache");
        return !"true".equalsIgnoreCase(noCache);
    }

    public Mono<Optional<CacheHit>> lookup(TenantContext tenant, ChatCompletionRequest req) {
        String prompt = canonicalPrompt(req);
        String family = modelFamily(req.model());
        String vecLiteral = LocalHashEmbedder.toPgVectorLiteral(embedder.embed(prompt));

        return Mono.fromCallable(() -> {
            List<CacheHit> rows = jdbcTemplate.query(
                    """
                    SELECT response_json, tokens_saved, 1 - (embedding <=> ?::vector) AS similarity
                    FROM cache_entries
                    WHERE tenant_id = ?
                      AND model_family = ?
                      AND expires_at > now()
                    ORDER BY embedding <=> ?::vector
                    LIMIT 1
                    """,
                    (rs, rowNum) -> {
                        double sim = rs.getDouble("similarity");
                        if (sim < similarityThreshold) {
                            return null;
                        }
                        try {
                            ChatCompletionResponse resp = objectMapper.readValue(
                                    rs.getString("response_json"), ChatCompletionResponse.class);
                            return new CacheHit(resp, sim, rs.getInt("tokens_saved"));
                        } catch (Exception e) {
                            return null;
                        }
                    },
                    vecLiteral, tenant.tenantId(), family, vecLiteral
            );
            Optional<CacheHit> match = rows.stream().filter(r -> r != null).findFirst();
            if (match.isPresent()) {
                hits.incrementAndGet();
                tokensSaved.addAndGet(match.get().tokensSaved());
            } else {
                misses.incrementAndGet();
            }
            return match;
        })
        .subscribeOn(Schedulers.boundedElastic())
        .onErrorResume(ex -> {
            log.warn("Semantic cache lookup failed (degrading to miss): {}", ex.getMessage());
            misses.incrementAndGet();
            return Mono.just(Optional.empty());
        });
    }

    public Mono<Void> store(TenantContext tenant, ChatCompletionRequest req, ChatCompletionResponse resp) {
        if (tenant.cacheTtlSeconds() <= 0) {
            return Mono.empty();
        }
        String prompt = canonicalPrompt(req);
        String family = modelFamily(req.model());
        String vecLiteral = LocalHashEmbedder.toPgVectorLiteral(embedder.embed(prompt));
        int savedTokens = resp.usage() != null ? resp.usage().totalTokens() : 0;
        Instant expiresAt = clock.instant().plusSeconds(tenant.cacheTtlSeconds());

        return Mono.fromRunnable(() -> {
            try {
                String json = objectMapper.writeValueAsString(resp);
                jdbcTemplate.update(
                        """
                        INSERT INTO cache_entries (id, tenant_id, model_family, prompt_text, embedding, response_json, tokens_saved, expires_at)
                        VALUES (?, ?, ?, ?, ?::vector, ?, ?, ?)
                        """,
                        UUID.randomUUID(), tenant.tenantId(), family, prompt, vecLiteral, json, savedTokens, Timestamp.from(expiresAt)
                );
            } catch (Exception ex) {
                log.warn("Semantic cache store failed: {}", ex.getMessage());
            }
        })
        .subscribeOn(Schedulers.boundedElastic())
        .then();
    }

    public Mono<Integer> invalidateTenant(UUID tenantId) {
        return Mono.fromCallable(() ->
                jdbcTemplate.update("DELETE FROM cache_entries WHERE tenant_id = ?", tenantId)
        ).subscribeOn(Schedulers.boundedElastic());
    }

    public CacheStats getStats() {
        long h = hits.get();
        long m = misses.get();
        long total = h + m;
        double hitRate = total == 0 ? 0.0 : (double) h / total;
        long savedTok = tokensSaved.get();
        double savedUsd = (savedTok / 1000.0) * ESTIMATED_USD_PER_1K_TOKENS;
        return new CacheStats(h, m, hitRate, savedTok, savedUsd);
    }

    static String canonicalPrompt(ChatCompletionRequest req) {
        if (req.messages() == null) return "";
        return req.messages().stream()
                .map(m -> (m.role() == null ? "user" : m.role()) + ":" + (m.content() == null ? "" : m.content()))
                .collect(Collectors.joining("\n"));
    }

    static String modelFamily(String model) {
        if (model == null) return "default";
        String m = model.toLowerCase(Locale.ROOT);
        if (m.startsWith("ollama/")) m = m.substring("ollama/".length());
        int colon = m.indexOf(':');
        if (colon > 0) m = m.substring(0, colon);
        if (m.startsWith("llama")) return "llama";
        if (m.startsWith("qwen")) return "qwen";
        if (m.startsWith("mock-gpt")) return "mock-gpt";
        return m;
    }

    public record CacheHit(ChatCompletionResponse response, double similarity, int tokensSaved) {}

    public record CacheStats(long hits, long misses, double hitRate, long estimatedTokensSaved, double estimatedCostSavedUsd) {}
}
