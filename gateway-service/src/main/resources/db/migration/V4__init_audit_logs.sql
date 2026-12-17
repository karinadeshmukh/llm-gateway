-- Phase 7: Audit log table (raw prompts omitted unless tenant opts in, PII-redacted)

CREATE TABLE IF NOT EXISTS audit_logs (
    id                UUID PRIMARY KEY,
    tenant_id         UUID         NOT NULL,
    correlation_id    VARCHAR(128) NOT NULL,
    model_requested   VARCHAR(120) NOT NULL,
    model_served      VARCHAR(120) NOT NULL,
    provider          VARCHAR(64)  NOT NULL,
    cache_hit         BOOLEAN      NOT NULL DEFAULT false,
    fallback_used     BOOLEAN      NOT NULL DEFAULT false,
    prompt_tokens     INTEGER      NOT NULL DEFAULT 0,
    completion_tokens INTEGER      NOT NULL DEFAULT 0,
    total_tokens      INTEGER      NOT NULL DEFAULT 0,
    latency_ms        BIGINT       NOT NULL DEFAULT 0,
    status            VARCHAR(32)  NOT NULL,
    redacted_prompt   TEXT,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_audit_logs_tenant_created
    ON audit_logs (tenant_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_audit_logs_correlation_id
    ON audit_logs (correlation_id);
