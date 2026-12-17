# Resume Bullets

1. **Architected a multi-tenant AI Gateway** in Java 21, Spring Boot 3.4, and Spring Cloud Gateway (WebFlux) exposing OpenAI-compatible `/v1/chat/completions` (SSE streaming) and `/v1/embeddings` endpoints across local Ollama and fallback providers.
2. **Prevented budget overspend under concurrency** by implementing atomic Redis Lua token-bucket rate limiters (RPM + TPM) and pre-call reservation / post-call reconciliation scripts, verified with parallel load tests (`BudgetConcurrencyIT`).
3. **Cut redundant inference calls by 70.6% to 83.3%** by building a tenant-isolated semantic cache using PostgreSQL `pgvector` (HNSW cosine index) with configurable temperature/no-cache bypass rules and per-tenant TTLs.
4. **Improved upstream resilience** using Resilience4j per-provider circuit breakers, jittered retries on transient errors, per-tenant bulkheads, configurable fallback chains, and graceful mid-stream SSE error recovery.
5. **Built event-driven cost attribution & privacy-safe observability** using Kafka (idempotent consumer + `BigDecimal` pricing engine), Micrometer/Prometheus histograms, Grafana dashboards, OpenTelemetry correlation IDs, and opt-in PII-redacted audit logs; sustained **130.3 req/s at 15.16ms overall p95 latency (28.15ms on `200 OK`)** in k6 load tests.
