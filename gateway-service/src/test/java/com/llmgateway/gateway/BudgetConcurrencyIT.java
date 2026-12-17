package com.llmgateway.gateway;

import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.budget.BudgetService;
import com.llmgateway.gateway.ratelimit.RateLimiterService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies Redis Lua atomicity against the local Redis instance (started via docker compose).
 */
@SpringBootTest
class BudgetConcurrencyIT {

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @Test
    void parallelRequestsCannotOverspendMonthlyTokenBudget() {
        UUID tenantId = UUID.randomUUID();
        TenantContext tenant = new TenantContext(
                true, tenantId, "concurrent-team", "starter",
                1000, 1_000_000, 1000L, new BigDecimal("10.00"), 80, 3600, false
        );

        // 25 parallel requests each trying to reserve 100 tokens against a 1000-token budget.
        // Exactly 10 must succeed and 15 must be rejected; total reserved must equal 1000.
        List<BudgetService.BudgetReservation> results = Flux.range(0, 25)
                .flatMap(i -> budgetService.reserve(tenant, 100).subscribeOn(Schedulers.parallel()), 25)
                .collectList()
                .block();

        assertThat(results).isNotNull().hasSize(25);
        long allowedCount = results.stream().filter(BudgetService.BudgetReservation::allowed).count();
        long rejectedCount = results.stream().filter(r -> !r.allowed()).count();

        assertThat(allowedCount).isEqualTo(10);
        assertThat(rejectedCount).isEqualTo(15);

        String stored = redisTemplate.opsForValue().get(budgetService.budgetKey(tenantId)).block();
        assertThat(Long.parseLong(stored)).isEqualTo(1000L);

        // Reconcile one request from 100 reserved -> 40 actual tokens
        Long afterReconcile = budgetService.reconcile(tenantId, 100, 40).block();
        assertThat(afterReconcile).isEqualTo(940L);
    }

    @Test
    void rateLimiterEnforcesRpmAndReturnsRetryAfter() {
        UUID tenantId = UUID.randomUUID();
        TenantContext tenant = new TenantContext(
                true, tenantId, "rl-team", "starter",
                3, 100_000, 1_000_000L, new BigDecimal("10.00"), 80, 3600, false
        );

        for (int i = 0; i < 3; i++) {
            var d = rateLimiterService.checkAndConsume(tenant, 50).block();
            assertThat(d).isNotNull();
            assertThat(d.allowed()).isTrue();
        }

        var blocked = rateLimiterService.checkAndConsume(tenant, 50).block();
        assertThat(blocked).isNotNull();
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isGreaterThanOrEqualTo(1);
    }
}
