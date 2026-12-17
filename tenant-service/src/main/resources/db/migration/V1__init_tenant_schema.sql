-- Phase 1: Multi-tenant plans, tenants, and hashed API keys

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE plans (
    id                      UUID PRIMARY KEY,
    name                    VARCHAR(64)    NOT NULL UNIQUE,
    rpm_limit               INTEGER        NOT NULL CHECK (rpm_limit > 0),
    tpm_limit               INTEGER        NOT NULL CHECK (tpm_limit > 0),
    monthly_token_budget    BIGINT         NOT NULL CHECK (monthly_token_budget > 0),
    monthly_cost_budget_usd NUMERIC(12, 4) NOT NULL CHECK (monthly_cost_budget_usd > 0),
    soft_limit_pct          INTEGER        NOT NULL DEFAULT 80 CHECK (soft_limit_pct BETWEEN 1 AND 100),
    cache_ttl_seconds       INTEGER        NOT NULL DEFAULT 3600 CHECK (cache_ttl_seconds >= 0),
    created_at              TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE tenants (
    id                     UUID PRIMARY KEY,
    name                   VARCHAR(120) NOT NULL UNIQUE,
    status                 VARCHAR(32)  NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    plan_id                UUID         NOT NULL REFERENCES plans(id),
    prompt_logging_enabled BOOLEAN      NOT NULL DEFAULT false,
    alert_webhook_url      VARCHAR(512),
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_tenants_plan_id ON tenants(plan_id);
CREATE INDEX idx_tenants_status  ON tenants(status);

CREATE TABLE api_keys (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    name         VARCHAR(120) NOT NULL,
    key_prefix   VARCHAR(16)  NOT NULL,
    key_hash     CHAR(64)     NOT NULL UNIQUE,
    status       VARCHAR(32)  NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    expires_at   TIMESTAMPTZ,
    revoked_at   TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_api_keys_tenant_id ON api_keys(tenant_id);
CREATE INDEX idx_api_keys_active    ON api_keys(key_hash) WHERE status = 'ACTIVE';

-- Seed default plans for local development
INSERT INTO plans (id, name, rpm_limit, tpm_limit, monthly_token_budget, monthly_cost_budget_usd, soft_limit_pct, cache_ttl_seconds)
VALUES
    ('11111111-1111-1111-1111-111111111111', 'starter', 60, 40000, 1000000, 25.0000, 80, 3600),
    ('22222222-2222-2222-2222-222222222222', 'pro',     300, 250000, 20000000, 500.0000, 80, 7200);
