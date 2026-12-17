package com.llmgateway.usage.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "pricing", uniqueConstraints = @UniqueConstraint(columnNames = {"provider", "model"}))
public class Pricing {

    @Id
    private UUID id;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "input_cost_per_1k_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal inputCostPer1kUsd;

    @Column(name = "output_cost_per_1k_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal outputCostPer1kUsd;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Pricing() {}

    public Pricing(String provider, String model, BigDecimal inputCostPer1kUsd, BigDecimal outputCostPer1kUsd) {
        this.id = UUID.randomUUID();
        this.provider = provider;
        this.model = model;
        this.inputCostPer1kUsd = inputCostPer1kUsd;
        this.outputCostPer1kUsd = outputCostPer1kUsd;
        this.updatedAt = Instant.now();
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public BigDecimal getInputCostPer1kUsd() { return inputCostPer1kUsd; }
    public void setInputCostPer1kUsd(BigDecimal inputCostPer1kUsd) { this.inputCostPer1kUsd = inputCostPer1kUsd; }
    public BigDecimal getOutputCostPer1kUsd() { return outputCostPer1kUsd; }
    public void setOutputCostPer1kUsd(BigDecimal outputCostPer1kUsd) { this.outputCostPer1kUsd = outputCostPer1kUsd; }
    public Instant getUpdatedAt() { return updatedAt; }
}
