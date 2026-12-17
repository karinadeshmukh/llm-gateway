-- Phase 4: Pricing table, daily per-tenant usage aggregation, and idempotent event log

CREATE TABLE pricing (
    id                      UUID PRIMARY KEY,
    provider                VARCHAR(64)    NOT NULL,
    model                   VARCHAR(120)   NOT NULL,
    input_cost_per_1k_usd   NUMERIC(12, 6) NOT NULL CHECK (input_cost_per_1k_usd >= 0),
    output_cost_per_1k_usd  NUMERIC(12, 6) NOT NULL CHECK (output_cost_per_1k_usd >= 0),
    updated_at              TIMESTAMPTZ    NOT NULL DEFAULT now(),
    UNIQUE (provider, model)
);

CREATE TABLE usage_records (
    id                UUID PRIMARY KEY,
    tenant_id         UUID           NOT NULL,
    model             VARCHAR(120)   NOT NULL,
    usage_date        DATE           NOT NULL,
    request_count     BIGINT         NOT NULL DEFAULT 0,
    prompt_tokens     BIGINT         NOT NULL DEFAULT 0,
    completion_tokens BIGINT         NOT NULL DEFAULT 0,
    total_tokens      BIGINT         NOT NULL DEFAULT 0,
    cost_usd          NUMERIC(14, 6) NOT NULL DEFAULT 0,
    cache_hits        BIGINT         NOT NULL DEFAULT 0,
    fallback_count    BIGINT         NOT NULL DEFAULT 0,
    updated_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, model, usage_date)
);

CREATE INDEX idx_usage_records_tenant_date ON usage_records(tenant_id, usage_date);
CREATE INDEX idx_usage_records_date ON usage_records(usage_date);

CREATE TABLE processed_usage_events (
    event_id     UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Seed pricing for mock and local Ollama models
INSERT INTO pricing (id, provider, model, input_cost_per_1k_usd, output_cost_per_1k_usd)
VALUES
    ('aaaa1111-1111-1111-1111-111111111111', 'mock',   'mock-gpt-4o',      0.005000, 0.015000),
    ('aaaa2222-2222-2222-2222-222222222222', 'mock',   'mock-embed',       0.000100, 0.000000),
    ('aaaa3333-3333-3333-3333-333333333333', 'ollama', 'llama3.2',         0.000000, 0.000000),
    ('aaaa4444-4444-4444-4444-444444444444', 'ollama', 'qwen2.5',          0.000000, 0.000000),
    ('aaaa5555-5555-5555-5555-555555555555', 'ollama', 'nomic-embed-text', 0.000000, 0.000000);
