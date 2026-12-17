package com.llmgateway.tenant.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TenantStatus status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private Plan plan;

    @Column(name = "prompt_logging_enabled", nullable = false)
    private boolean promptLoggingEnabled;

    @Column(name = "alert_webhook_url", length = 512)
    private String alertWebhookUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Tenant() {}

    public Tenant(String name, Plan plan, boolean promptLoggingEnabled, String alertWebhookUrl) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.status = TenantStatus.ACTIVE;
        this.plan = plan;
        this.promptLoggingEnabled = promptLoggingEnabled;
        this.alertWebhookUrl = alertWebhookUrl;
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
    public TenantStatus getStatus() { return status; }
    public void setStatus(TenantStatus status) { this.status = status; }
    public Plan getPlan() { return plan; }
    public void setPlan(Plan plan) { this.plan = plan; }
    public boolean isPromptLoggingEnabled() { return promptLoggingEnabled; }
    public void setPromptLoggingEnabled(boolean promptLoggingEnabled) { this.promptLoggingEnabled = promptLoggingEnabled; }
    public String getAlertWebhookUrl() { return alertWebhookUrl; }
    public void setAlertWebhookUrl(String alertWebhookUrl) { this.alertWebhookUrl = alertWebhookUrl; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
