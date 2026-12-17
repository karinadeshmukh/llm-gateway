package com.llmgateway.common.security;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Authenticated tenant metadata resolved from an API key and attached to each gateway request.
 */
public record TenantContext(
        boolean valid,
        UUID tenantId,
        String tenantName,
        String planName,
        int rpmLimit,
        int tpmLimit,
        long monthlyTokenBudget,
        BigDecimal monthlyCostBudgetUsd,
        int softLimitPct,
        int cacheTtlSeconds,
        boolean promptLoggingEnabled
) {
    public static final String EXCHANGE_ATTRIBUTE = "LLM_GW_TENANT_CONTEXT";
}
