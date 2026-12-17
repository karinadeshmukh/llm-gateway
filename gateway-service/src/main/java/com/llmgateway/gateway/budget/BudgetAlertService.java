package com.llmgateway.gateway.budget;

import com.llmgateway.common.security.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneOffset;

/**
 * Emits deduplicated budget threshold alerts (80% soft limit, 100% hard limit).
 * Uses Redis SETNX so each threshold fires at most once per tenant per billing month.
 */
@Service
public class BudgetAlertService {

    private static final Logger log = LoggerFactory.getLogger(BudgetAlertService.class);
    private static final Duration ALERT_DEDUP_TTL = Duration.ofDays(35);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final Clock clock;

    public BudgetAlertService(ReactiveStringRedisTemplate redisTemplate, Clock clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
    }

    public Mono<Void> notifyIfThresholdCrossed(TenantContext tenant, int thresholdPct, long usedTokens) {
        YearMonth ym = YearMonth.now(clock.withZone(ZoneOffset.UTC));
        String dedupKey = "budget:alert:" + tenant.tenantId() + ":" + ym + ":" + thresholdPct;

        return redisTemplate.opsForValue()
                .setIfAbsent(dedupKey, String.valueOf(usedTokens), ALERT_DEDUP_TTL)
                .filter(Boolean.TRUE::equals)
                .doOnNext(firstTime -> log.warn(
                        "BUDGET_ALERT tenantId={} tenantName={} thresholdPct={} usedTokens={} monthlyBudget={}",
                        tenant.tenantId(), tenant.tenantName(), thresholdPct, usedTokens, tenant.monthlyTokenBudget()
                ))
                .onErrorResume(ex -> Mono.empty())
                .then();
    }
}
