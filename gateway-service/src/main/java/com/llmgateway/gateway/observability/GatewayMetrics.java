package com.llmgateway.gateway.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class GatewayMetrics {

    private final MeterRegistry registry;

    public GatewayMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordRequest(String tenantName, String modelServed, String provider,
                              String status, boolean cacheHit, boolean fallbackUsed,
                              int promptTokens, int completionTokens, long latencyMs) {
        String tenant = safe(tenantName);
        String model = safe(modelServed);
        String prov = safe(provider);

        Counter.builder("llm_gateway_requests_total")
                .tag("tenant", tenant)
                .tag("model", model)
                .tag("provider", prov)
                .tag("status", safe(status))
                .tag("cache_hit", String.valueOf(cacheHit))
                .tag("fallback_used", String.valueOf(fallbackUsed))
                .register(registry)
                .increment();

        Timer.builder("llm_gateway_request_latency")
                .publishPercentileHistogram()
                .tag("tenant", tenant)
                .tag("model", model)
                .tag("provider", prov)
                .register(registry)
                .record(Duration.ofMillis(Math.max(0, latencyMs)));

        if (promptTokens > 0) {
            Counter.builder("llm_gateway_tokens_total")
                    .tag("tenant", tenant)
                    .tag("model", model)
                    .tag("type", "prompt")
                    .register(registry)
                    .increment(promptTokens);
        }
        if (completionTokens > 0) {
            Counter.builder("llm_gateway_tokens_total")
                    .tag("tenant", tenant)
                    .tag("model", model)
                    .tag("type", "completion")
                    .register(registry)
                    .increment(completionTokens);
        }
        if (cacheHit) {
            Counter.builder("llm_gateway_cache_hits_total")
                    .tag("tenant", tenant)
                    .tag("model", model)
                    .register(registry)
                    .increment();
        } else {
            Counter.builder("llm_gateway_cache_misses_total")
                    .tag("tenant", tenant)
                    .tag("model", model)
                    .register(registry)
                    .increment();
        }
        if (fallbackUsed) {
            Counter.builder("llm_gateway_fallbacks_total")
                    .tag("tenant", tenant)
                    .tag("model", model)
                    .register(registry)
                    .increment();
        }
    }

    public void recordError(String tenantName, String model, String errorType) {
        Counter.builder("llm_gateway_errors_total")
                .tag("tenant", safe(tenantName))
                .tag("model", safe(model))
                .tag("error_type", safe(errorType))
                .register(registry)
                .increment();
    }

    private String safe(String v) {
        return (v == null || v.isBlank()) ? "unknown" : v;
    }
}
