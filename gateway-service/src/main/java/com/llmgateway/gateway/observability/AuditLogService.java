package com.llmgateway.gateway.observability;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.security.PiiRedactor;
import com.llmgateway.common.security.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final JdbcTemplate jdbcTemplate;

    public AuditLogService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Mono<Void> recordAsync(TenantContext tenant,
                                  String correlationId,
                                  String modelRequested,
                                  String modelServed,
                                  String provider,
                                  boolean cacheHit,
                                  boolean fallbackUsed,
                                  int promptTokens,
                                  int completionTokens,
                                  int totalTokens,
                                  long latencyMs,
                                  String status,
                                  ChatCompletionRequest request) {
        String redactedPrompt = null;
        if (tenant.promptLoggingEnabled() && request != null && request.messages() != null) {
            String raw = request.messages().stream()
                    .map(m -> (m.role() == null ? "user" : m.role()) + ": " + (m.content() == null ? "" : m.content()))
                    .collect(Collectors.joining("\n"));
            redactedPrompt = PiiRedactor.redact(raw);
        }

        final String finalPrompt = redactedPrompt;
        return Mono.fromRunnable(() -> {
            try {
                jdbcTemplate.update(
                        """
                        INSERT INTO audit_logs (
                            id, tenant_id, correlation_id, model_requested, model_served, provider,
                            cache_hit, fallback_used, prompt_tokens, completion_tokens, total_tokens,
                            latency_ms, status, redacted_prompt, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        UUID.randomUUID(),
                        tenant.tenantId(),
                        correlationId != null ? correlationId : UUID.randomUUID().toString(),
                        modelRequested,
                        modelServed,
                        provider,
                        cacheHit,
                        fallbackUsed,
                        promptTokens,
                        completionTokens,
                        totalTokens,
                        latencyMs,
                        status,
                        finalPrompt,
                        Timestamp.from(Instant.now())
                );
            } catch (Exception ex) {
                log.warn("Failed to persist audit log (correlationId={}): {}", correlationId, ex.getMessage());
            }
        }).subscribeOn(Schedulers.boundedElastic()).then();
    }

    public Mono<List<AuditLogEntry>> findRecentByTenant(UUID tenantId, int limit) {
        int clamped = Math.max(1, Math.min(limit, 200));
        return Mono.fromCallable(() -> jdbcTemplate.query(
                """
                SELECT id, tenant_id, correlation_id, model_requested, model_served, provider,
                       cache_hit, fallback_used, prompt_tokens, completion_tokens, total_tokens,
                       latency_ms, status, redacted_prompt, created_at
                FROM audit_logs
                WHERE tenant_id = ?
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new AuditLogEntry(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getString("correlation_id"),
                        rs.getString("model_requested"),
                        rs.getString("model_served"),
                        rs.getString("provider"),
                        rs.getBoolean("cache_hit"),
                        rs.getBoolean("fallback_used"),
                        rs.getInt("prompt_tokens"),
                        rs.getInt("completion_tokens"),
                        rs.getInt("total_tokens"),
                        rs.getLong("latency_ms"),
                        rs.getString("status"),
                        rs.getString("redacted_prompt"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                tenantId, clamped
        )).subscribeOn(Schedulers.boundedElastic());
    }

    public record AuditLogEntry(
            UUID id,
            UUID tenantId,
            String correlationId,
            String modelRequested,
            String modelServed,
            String provider,
            boolean cacheHit,
            boolean fallbackUsed,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            long latencyMs,
            String status,
            String redactedPrompt,
            Instant createdAt
    ) {}
}
