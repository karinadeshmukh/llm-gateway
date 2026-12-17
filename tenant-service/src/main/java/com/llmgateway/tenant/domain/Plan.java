package com.llmgateway.tenant.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "plans")
public class Plan {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 64)
    private String name;

    @Column(name = "rpm_limit", nullable = false)
    private int rpmLimit;

    @Column(name = "tpm_limit", nullable = false)
    private int tpmLimit;

    @Column(name = "monthly_token_budget", nullable = false)
    private long monthlyTokenBudget;

    @Column(name = "monthly_cost_budget_usd", nullable = false, precision = 12, scale = 4)
    private BigDecimal monthlyCostBudgetUsd;

    @Column(name = "soft_limit_pct", nullable = false)
    private int softLimitPct = 80;

    @Column(name = "cache_ttl_seconds", nullable = false)
    private int cacheTtlSeconds = 3600;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Plan() {}

    public Plan(String name, int rpmLimit, int tpmLimit, long monthlyTokenBudget,
                BigDecimal monthlyCostBudgetUsd, int softLimitPct, int cacheTtlSeconds) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.rpmLimit = rpmLimit;
        this.tpmLimit = tpmLimit;
        this.monthlyTokenBudget = monthlyTokenBudget;
        this.monthlyCostBudgetUsd = monthlyCostBudgetUsd;
        this.softLimitPct = softLimitPct;
        this.cacheTtlSeconds = cacheTtlSeconds;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getRpmLimit() { return rpmLimit; }
    public void setRpmLimit(int rpmLimit) { this.rpmLimit = rpmLimit; }
    public int getTpmLimit() { return tpmLimit; }
    public void setTpmLimit(int tpmLimit) { this.tpmLimit = tpmLimit; }
    public long getMonthlyTokenBudget() { return monthlyTokenBudget; }
    public void setMonthlyTokenBudget(long monthlyTokenBudget) { this.monthlyTokenBudget = monthlyTokenBudget; }
    public BigDecimal getMonthlyCostBudgetUsd() { return monthlyCostBudgetUsd; }
    public void setMonthlyCostBudgetUsd(BigDecimal monthlyCostBudgetUsd) { this.monthlyCostBudgetUsd = monthlyCostBudgetUsd; }
    public int getSoftLimitPct() { return softLimitPct; }
    public void setSoftLimitPct(int softLimitPct) { this.softLimitPct = softLimitPct; }
    public int getCacheTtlSeconds() { return cacheTtlSeconds; }
    public void setCacheTtlSeconds(int cacheTtlSeconds) { this.cacheTtlSeconds = cacheTtlSeconds; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
