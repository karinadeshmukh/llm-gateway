# LLM Gateway with Token Budgets

A production-style, multi-tenant AI gateway built with **Java 21**, **Spring Boot 3.4**, **Spring Cloud Gateway (WebFlux)**, **Redis Lua**, **PostgreSQL + pgvector**, **Apache Kafka**, and **Resilience4j**.

It sits in front of local (Ollama) and mock/cloud AI providers behind **one OpenAI-compatible API** (`/v1/chat/completions` with SSE streaming, `/v1/embeddings`) while enforcing tenant isolation, dual rate limits (RPM and TPM), atomic monthly token budgets, semantic caching, automated fallback chains, and PII-safe audit logging.

---

## Table of Contents
1. [Problem Statement](#1-problem-statement)
2. [System Architecture](#2-system-architecture)
3. [Request Lifecycle](#3-request-lifecycle)
4. [Module Layout](#4-module-layout)
5. [Database Schema & Indexing](#5-database-schema--indexing)
6. [Resilience, Concurrency & Graceful Degradation](#6-resilience-concurrency--graceful-degradation)
7. [Quick Start](#7-quick-start)
8. [Configuration Reference](#8-configuration-reference)
9. [API Walkthrough (`curl`)](#9-api-walkthrough-curl)
10. [Load Test & Evaluation Results](#10-load-test--evaluation-results)
11. [What I Would Improve Next](#11-what-i-would-improve-next)

---

## 1. Problem Statement

Engineering teams integrating LLMs across multiple internal apps or external customers face four recurring operational challenges:

1. **Unbounded token spend**: A single runaway loop or unthrottled tenant can exhaust a monthly AI budget within minutes.
2. **Upstream provider fragility**: Single-model outages, transient `5xx` spikes, and tail-latency stalls cascade directly into user-facing failures.
3. **Redundant inference cost**: Repeated or paraphrased prompts pay full latency and token cost on every request.
4. **Governance & compliance gaps**: Without a central control plane, teams lack hashed API-key lifecycle management, per-tenant cost attribution, and PII-redacted audit trails.

This gateway solves all four at the edge without requiring client applications to change their OpenAI SDK integration.

---

## 2. System Architecture

```mermaid
flowchart LR
    Client["Tenant App / OpenAI SDK"] -->|"Bearer sk-gw-..."| GW["gateway-service :8080<br/>(WebFlux + Resilience4j)"]
    Admin["Admin / Viewer"] -->|"JWT (RBAC)"| TS["tenant-service :8081"]
    Admin -->|"JWT (RBAC)"| US["usage-service :8082"]

    GW -->|"Validate Key (15s TTL cache)"| TS
    GW -->|"Lua: RPM/TPM + Budget Reserve/Reconcile"| Redis[("Redis 7")]
    GW -->|"pgvector HNSW Similarity + Audit Logs"| PG[("PostgreSQL 16 + pgvector")]
    GW -->|"Async UsageEvent (key=tenantId)"| Kafka["Apache Kafka (KRaft)"]
    GW -->|"Primary / Fallback"| Ollama["Local Ollama :11434"]
    GW -->|"Test / Fallback"| Mock["MockLlmProvider"]

    Kafka -->|"Idempotent Consumer"| US
    US -->|"Pricing + Daily Aggregation"| PG
    TS --> PG

    Prom["Prometheus :9090"] -->|"/actuator/prometheus"| GW
    Grafana["Grafana :3000"] --> Prom
```

### Key Architectural Choices
* **In-process provider adapters**: `LlmProvider` implementations (`OllamaLlmProvider`, `MockLlmProvider`) live inside `gateway-service` rather than a separate microservice, avoiding an extra network hop on the hot SSE token-streaming path.
* **No Eureka or Config Server**: Container DNS (`http://tenant-service:8081`) and environment variables provide zero-boilerplate discovery and configuration in Docker Compose and Kubernetes.

---

## 3. Request Lifecycle

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant GW as gateway-service
    participant TS as tenant-service
    participant R as Redis (Lua)
    participant PG as Postgres (pgvector)
    participant P as Provider (Ollama / Mock)
    participant K as Kafka

    C->>GW: POST /v1/chat/completions (Bearer sk-gw-...)
    GW->>GW: CorrelationIdWebFilter (X-Correlation-Id)
    GW->>TS: Validate SHA-256 key (cached 15s)
    GW->>R: rate_limit_token_bucket.lua (RPM + TPM)
    alt Rate limit exceeded
        GW-->>C: 429 Too Many Requests + Retry-After
    end
    GW->>PG: Semantic cache lookup (tenant_id + model_family)
    alt Cosine similarity >= 0.90
        GW->>K: Publish UsageEvent (cacheHit=true)
        GW-->>C: 200 OK (X-Cache: HIT)
    else Cache miss or bypass
        GW->>R: budget_reserve.lua (atomic INCRBY if <= limit)
        alt Budget exceeded
            GW-->>C: 429 insufficient_quota + 100% alert
        end
        GW->>P: Call primary (Timeout + Retry + CircuitBreaker + Bulkhead)
        alt Primary fails before first chunk
            GW->>P: Fallback chain -> secondary -> mock -> degraded
        end
        GW->>PG: Store embedding in cache_entries + write audit_log
        GW->>R: budget_reconcile.lua (delta = actual - reserved)
        GW->>K: Publish UsageEvent (async)
        GW-->>C: 200 OK (X-Cache: MISS)
    end
```

---

## 4. Module Layout

| Module | Port | Responsibility |
| :--- | :--- | :--- |
| `common` | N/A | OpenAI-compatible DTOs, `ApiErrorResponse`, `ApiKeyHasher` (SHA-256 + constant-time comparison), `PiiRedactor`, `UsageEvent` contract. |
| `tenant-service` | `8081` | Plan, tenant, and API-key CRUD; JWT RBAC (`ADMIN`, `VIEWER`); internal key validation (`/internal/v1/keys/validate`). |
| `gateway-service` | `8080` | Reactive edge API (`/v1/chat/completions`, `/v1/embeddings`, `/v1/cache`, `/v1/audit-logs`), Redis Lua rate limiter & budget reservation, pgvector semantic cache, Resilience4j fallback, Micrometer/Prometheus metrics. |
| `usage-service` | `8082` | Idempotent Kafka consumer (`llm.usage.events`), `BigDecimal` cost calculation from `pricing`, daily usage reporting APIs. |

---

## 5. Database Schema & Indexing

Each service manages its own Flyway history table (`flyway_schema_history`, `flyway_gateway_history`, `flyway_usage_history`) while sharing the `llm_gateway` PostgreSQL 16 + `pgvector` database:

* **`plans`, `tenants`, `api_keys`** (`tenant-service`):
  * `api_keys.key_hash` stores a 64-character SHA-256 hex digest (raw keys are returned once at creation/rotation).
  * Partial index `idx_api_keys_active ON api_keys(key_hash) WHERE status = 'ACTIVE'` keeps hot-path key validation fast and compact.
* **`cache_entries`** (`gateway-service`):
  * Stores 384-dimensional normalized embeddings (`vector(384)`) with `tenant_id`, `model_family`, and `expires_at`.
  * HNSW index `idx_cache_entries_embedding_hnsw ON cache_entries USING hnsw (embedding vector_cosine_ops)` enables sub-linear approximate nearest-neighbor cosine search, paired with `idx_cache_entries_tenant_family (tenant_id, model_family, expires_at)` for strict tenant isolation.
* **`audit_logs`** (`gateway-service`):
  * Indexed by `(tenant_id, created_at DESC)` and `correlation_id`. `redacted_prompt` is `NULL` unless the tenant opts in (`promptLoggingEnabled=true`), in which case emails and phone numbers are masked before persistence.
* **`pricing`, `usage_records`, `processed_usage_events`** (`usage-service`):
  * `usage_records` aggregates daily per-tenant, per-model metrics with a unique constraint on `(tenant_id, model, usage_date)`.
  * `processed_usage_events` deduplicates Kafka `event_id`s inside the same `@Transactional` boundary to guarantee idempotent at-least-once consumption.

---

## 6. Resilience, Concurrency & Graceful Degradation

### Preventing Budget Overspend Under Concurrency
A naive `GET` followed by `INCRBY` in Java suffers from a Time-Of-Check-to-Time-Of-Use (TOCTOU) race condition when parallel requests arrive near the budget ceiling. `gateway-service` executes `budget_reserve.lua` and `rate_limit_token_bucket.lua` atomically inside Redis's single-threaded Lua engine. After the provider responds (or fails/cancels mid-stream), `budget_reconcile.lua` adjusts `delta = actual - reserved` so unused tokens are immediately returned.

### Resilience4j Pipeline
Each upstream call is wrapped in `timeout -> Retry (exponential backoff + jitter on 5xx/IO/timeout only) -> CircuitBreaker (per provider) -> Bulkhead (per tenant)`.
* **Pre-chunk vs. mid-stream SSE failure**: If a stream fails before emitting any token chunk, the gateway transparently falls back to the next model in the chain. Once chunks have been flushed to the client, it emits a structured SSE error event followed by `[DONE]` and reconciles only the chunks delivered.

### Graceful Degradation Matrix
| Dependency | Failure Behavior |
| :--- | :--- |
| **Redis down** | Configurable fail-open (`RATE_LIMIT_FAIL_OPEN=true`, `BUDGET_FAIL_OPEN=true`): logs warning, adds `X-Gateway-Degraded: redis-unavailable`, and serves traffic. |
| **PostgreSQL (pgvector) down** | Semantic cache degrades to a cache miss (`Optional.empty()`) and audit log writes log a warning without failing the LLM response. |
| **Kafka down** | `UsageEventPublisher` bounds producer blocking (`max.block.ms=1000`) and drops/logs the event without impacting live inference latency. |
| **All upstream providers down** | Returns a valid OpenAI-formatted degraded response (`model: degraded-fallback`) with `X-Gateway-Degraded: fallback-response`. |

---

## 7. Quick Start

### Option A: One-Command Docker Compose (Full Stack)
```powershell
docker compose up -d --build
```

Endpoints exposed:
* `gateway-service`: `http://localhost:8080`
* `tenant-service`: `http://localhost:8081`
* `usage-service`: `http://localhost:8082`
* `prometheus`: `http://localhost:9090`
* `grafana`: `http://localhost:3000` (default credentials `admin` / `admin`, dashboard in [llm-gateway-dashboard.json](observability/grafana/llm-gateway-dashboard.json))

### Option B: Local Development & Verification
```powershell
# 1. Start backing infrastructure
docker compose up -d postgres redis kafka prometheus grafana

# 2. Run unit + integration tests (Testcontainers + WireMock)
.\mvnw.cmd -pl common,gateway-service,usage-service -am verify

# 3. Install common locally and run services
.\mvnw.cmd install -DskipTests
.\mvnw.cmd -pl tenant-service spring-boot:run
.\mvnw.cmd -pl gateway-service spring-boot:run
.\mvnw.cmd -pl usage-service spring-boot:run
```

*(Note: For `TenantApiIT` on Windows Docker Desktop, set `$env:DOCKER_HOST="npipe:////./pipe/dockerDesktopLinuxEngine"` before running `.\mvnw.cmd -pl tenant-service verify`.)*

---

## 8. Configuration Reference

| Variable | Default | Description |
| :--- | :--- | :--- |
| `POSTGRES_HOST` / `POSTGRES_PORT` | `localhost` / `5432` | PostgreSQL + pgvector host and port |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | `llm_gateway` / `gateway` / `gateway_dev_pass` | Database credentials |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis host and port |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka broker address |
| `JWT_SECRET` | `dev-only-secret-...` | HS256 secret (minimum 32 bytes) for Admin API JWTs |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Local Ollama endpoint (`http://host.docker.internal:11434` in Docker) |
| `SEMANTIC_CACHE_THRESHOLD` | `0.90` | Minimum cosine similarity for a semantic cache hit |
| `SEMANTIC_CACHE_MAX_TEMPERATURE` | `0.3` | Requests above this temperature bypass semantic cache |
| `RATE_LIMIT_FAIL_OPEN` / `BUDGET_FAIL_OPEN` | `true` | Allow requests through if Redis is unreachable |

---

## 9. API Walkthrough (`curl`)

```bash
# 1. Mint a local ADMIN JWT
TOKEN=$(curl -s -X POST http://localhost:8081/api/v1/auth/token \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","roles":["ADMIN"]}' | jq -r .accessToken)

# 2. Create a tenant on the seeded 'pro' plan
TENANT_ID=$(curl -s -X POST http://localhost:8081/api/v1/admin/tenants \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"payments-team","planId":"22222222-2222-2222-2222-222222222222","promptLoggingEnabled":false}' | jq -r .id)

# 3. Create an API key (rawKey is returned ONLY once)
API_KEY=$(curl -s -X POST http://localhost:8081/api/v1/admin/tenants/$TENANT_ID/keys \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"prod-client"}' | jq -r .rawKey)

# 4. Call OpenAI-compatible chat completions (mock-gpt-4o or local ollama/llama3.2)
curl -s http://localhost:8080/v1/chat/completions \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"model":"mock-gpt-4o","temperature":0.1,"messages":[{"role":"user","content":"What is Spring Cloud Gateway?"}]}'

# 5. Streaming SSE
curl -N http://localhost:8080/v1/chat/completions \
  -H "Authorization: Bearer $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"model":"mock-gpt-4o","stream":true,"messages":[{"role":"user","content":"Stream a greeting"}]}'

# 6. Semantic cache stats & invalidation
curl -s http://localhost:8080/v1/cache/stats -H "Authorization: Bearer $API_KEY"
curl -s -X DELETE http://localhost:8080/v1/cache -H "Authorization: Bearer $API_KEY"

# 7. Usage report & provider circuit breaker health
curl -s http://localhost:8082/api/v1/admin/reports/usage -H "Authorization: Bearer $TOKEN"
curl -s http://localhost:8080/internal/v1/providers/health
```

---

## 10. Load Test & Evaluation Results

Run the k6 script against the running Docker Compose stack:
```powershell
docker run --rm --network llm_gateway_default `
  -v "${PWD}/loadtest:/scripts" `
  -e GATEWAY_URL=http://gateway-service:8080 `
  -e API_KEY=$API_KEY `
  grafana/k6 run /scripts/k6-gateway-test.js
```

* **Semantic Cache Unit Benchmark** (`SemanticCacheEvaluationTest`): **83.3% cache hit rate** (5/6 queries, 1,750 tokens saved).
* **k6 Load Test** (25 VUs, 50s, `pro` plan 300 RPM, 70% cacheable workload):
  * **Throughput**: `130.25 req/s` (6,517 requests, 100% passed `200` or `429` check)
  * **p95 Latency**: `15.16ms` overall (`28.15ms` on `200 OK` responses, `18.86ms` avg)
  * **Semantic Cache Hit Rate**: `70.64%` (`385 / 545` allowed requests served from `pgvector` cache)
  * **Rate Limiting**: `5,972` excess requests cleanly shed with `429 Too Many Requests` + `Retry-After`

---

## 11. What I Would Improve Next

1. **PostgreSQL table partitioning on `cache_entries` by `tenant_id`** so HNSW vector scans maintain high recall even when one tenant stores significantly more entries than others.
2. **Distributed Redis-backed Resilience4j circuit breaker state** so all gateway replicas share upstream provider outage signals immediately.
3. **Transactional outbox or dead-letter topic** for Kafka usage events so billing events remain durable during extended broker outages.
