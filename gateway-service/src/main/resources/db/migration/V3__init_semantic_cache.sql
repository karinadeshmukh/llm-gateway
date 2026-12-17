-- Phase 6: pgvector semantic cache isolated by tenant_id and model_family

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS cache_entries (
    id           UUID PRIMARY KEY,
    tenant_id    UUID         NOT NULL,
    model_family VARCHAR(64)  NOT NULL,
    prompt_text  TEXT         NOT NULL,
    embedding    vector(384)  NOT NULL,
    response_json TEXT        NOT NULL,
    tokens_saved INTEGER      NOT NULL DEFAULT 0,
    expires_at   TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_cache_entries_tenant_family
    ON cache_entries (tenant_id, model_family, expires_at);

CREATE INDEX IF NOT EXISTS idx_cache_entries_embedding_hnsw
    ON cache_entries USING hnsw (embedding vector_cosine_ops);
