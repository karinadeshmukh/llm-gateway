package com.llmgateway.common.events;

import java.time.Instant;
import java.util.UUID;

public record UsageEvent(
        UUID eventId,
        UUID tenantId,
        String tenantName,
        String provider,
        String modelRequested,
        String modelServed,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        boolean cacheHit,
        boolean fallbackUsed,
        long latencyMs,
        String status,
        Instant occurredAt
) {
    public static final String TOPIC = "llm.usage.events";
}
