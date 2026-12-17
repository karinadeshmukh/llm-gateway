package com.llmgateway.gateway.budget;

import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.config.GatewayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class BudgetService {

    private static final Logger log = LoggerFactory.getLogger(BudgetService.class);
    private static final long KEY_TTL_SECONDS = 35L * 24 * 3600; // 35 days

    private final ReactiveStringRedisTemplate redisTemplate;
    private final RedisScript<List<Long>> reserveScript;
    private final RedisScript<Long> reconcileScript;
    private final Clock clock;
    private final boolean failOpen;

    @SuppressWarnings("unchecked")
    public BudgetService(ReactiveStringRedisTemplate redisTemplate,
                         GatewayProperties properties,
                         Clock clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.failOpen = properties.budget() == null || properties.budget().failOpen();
        this.reserveScript = (RedisScript<List<Long>>) (RedisScript<?>) RedisScript.of(
                new ClassPathResource("redis/budget_reserve.lua"),
                List.class
        );
        this.reconcileScript = RedisScript.of(
                new ClassPathResource("redis/budget_reconcile.lua"),
                Long.class
        );
    }

    public Mono<BudgetReservation> reserve(TenantContext tenant, int estimatedTokens) {
        String key = budgetKey(tenant.tenantId());
        return redisTemplate.execute(
                        reserveScript,
                        List.of(key),
                        List.of(
                                String.valueOf(estimatedTokens),
                                String.valueOf(tenant.monthlyTokenBudget()),
                                String.valueOf(KEY_TTL_SECONDS)
                        )
                )
                .next()
                .map(res -> {
                    boolean allowed = res.get(0) == 1L;
                    long usedTokens = res.get(1);
                    int usagePct = res.get(2).intValue();
                    return new BudgetReservation(allowed, allowed ? estimatedTokens : 0, usedTokens, usagePct, false);
                })
                .onErrorResume(ex -> {
                    log.warn("Redis budget reservation unavailable (failOpen={}): {}", failOpen, ex.getMessage());
                    if (failOpen) {
                        return Mono.just(new BudgetReservation(true, 0, 0, 0, true));
                    }
                    return Mono.just(new BudgetReservation(false, 0, tenant.monthlyTokenBudget(), 100, true));
                });
    }

    public Mono<Long> reconcile(UUID tenantId, int reservedTokens, int actualTokens) {
        if (reservedTokens <= 0 && actualTokens <= 0) {
            return Mono.just(0L);
        }
        String key = budgetKey(tenantId);
        return redisTemplate.execute(
                        reconcileScript,
                        List.of(key),
                        List.of(
                                String.valueOf(reservedTokens),
                                String.valueOf(actualTokens),
                                String.valueOf(KEY_TTL_SECONDS)
                        )
                )
                .next()
                .onErrorResume(ex -> {
                    log.warn("Redis budget reconciliation failed for tenant {}: {}", tenantId, ex.getMessage());
                    return Mono.just(-1L);
                });
    }

    public String budgetKey(UUID tenantId) {
        YearMonth ym = YearMonth.now(clock.withZone(ZoneOffset.UTC));
        return "budget:tokens:" + tenantId + ":" + ym;
    }

    public record BudgetReservation(
            boolean allowed,
            int reservedTokens,
            long currentUsedTokens,
            int usagePct,
            boolean degraded
    ) {}
}
