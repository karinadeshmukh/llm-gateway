package com.llmgateway.usage.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "usage_records", uniqueConstraints = @UniqueConstraint(columnNames = {"tenant_id", "model", "usage_date"}))
public class UsageRecord {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    @Column(name = "request_count", nullable = false)
    private long requestCount;

    @Column(name = "prompt_tokens", nullable = false)
    private long promptTokens;

    @Column(name = "completion_tokens", nullable = false)
    private long completionTokens;

    @Column(name = "total_tokens", nullable = false)
    private long totalTokens;

    @Column(name = "cost_usd", nullable = false, precision = 14, scale = 6)
    private BigDecimal costUsd;

    @Column(name = "cache_hits", nullable = false)
    private long cacheHits;

    @Column(name = "fallback_count", nullable = false)
    private long fallbackCount;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UsageRecord() {}

    public UsageRecord(UUID tenantId, String model, LocalDate usageDate) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.model = model;
        this.usageDate = usageDate;
        this.costUsd = BigDecimal.ZERO;
        this.updatedAt = Instant.now();
    }

    public void addUsage(long prompt, long completion, long total, BigDecimal cost, boolean cacheHit, boolean fallbackUsed) {
        this.requestCount += 1;
        this.promptTokens += prompt;
        this.completionTokens += completion;
        this.totalTokens += total;
        this.costUsd = this.costUsd.add(cost);
        if (cacheHit) {
            this.cacheHits += 1;
        }
        if (fallbackUsed) {
            this.fallbackCount += 1;
        }
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getModel() { return model; }
    public LocalDate getUsageDate() { return usageDate; }
    public long getRequestCount() { return requestCount; }
    public long getPromptTokens() { return promptTokens; }
    public long getCompletionTokens() { return completionTokens; }
    public long getTotalTokens() { return totalTokens; }
    public BigDecimal getCostUsd() { return costUsd; }
    public long getCacheHits() { return cacheHits; }
    public long getFallbackCount() { return fallbackCount; }
    public Instant getUpdatedAt() { return updatedAt; }
}
