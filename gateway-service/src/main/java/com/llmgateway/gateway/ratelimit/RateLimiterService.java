package com.llmgateway.gateway.ratelimit;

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
import java.util.List;

@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final RedisScript<List<Long>> script;
    private final Clock clock;
    private final boolean failOpen;

    @SuppressWarnings("unchecked")
    public RateLimiterService(ReactiveStringRedisTemplate redisTemplate,
                              GatewayProperties properties,
                              Clock clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.failOpen = properties.rateLimit() == null || properties.rateLimit().failOpen();
        this.script = (RedisScript<List<Long>>) (RedisScript<?>) RedisScript.of(
                new ClassPathResource("redis/rate_limit_token_bucket.lua"),
                List.class
        );
    }

    public Mono<RateLimitDecision> checkAndConsume(TenantContext tenant, int estimatedTokens) {
        String reqKey = "rl:req:" + tenant.tenantId();
        String tokKey = "rl:tok:" + tenant.tenantId();
        long nowMs = clock.millis();

        return redisTemplate.execute(
                        script,
                        List.of(reqKey, tokKey),
                        List.of(
                                String.valueOf(tenant.rpmLimit()),
                                String.valueOf(tenant.tpmLimit()),
                                String.valueOf(estimatedTokens),
                                String.valueOf(nowMs)
                        )
                )
                .next()
                .map(res -> {
                    boolean allowed = res.get(0) == 1L;
                    long remainingReq = res.get(1);
                    long remainingTok = res.get(2);
                    long retryAfter = res.get(3);
                    return new RateLimitDecision(allowed, remainingReq, remainingTok, retryAfter, false);
                })
                .onErrorResume(ex -> {
                    log.warn("Redis rate-limiter unavailable (failOpen={}): {}", failOpen, ex.getMessage());
                    if (failOpen) {
                        return Mono.just(new RateLimitDecision(true, tenant.rpmLimit(), tenant.tpmLimit(), 0, true));
                    }
                    return Mono.just(new RateLimitDecision(false, 0, 0, 5, true));
                });
    }

    public record RateLimitDecision(
            boolean allowed,
            long remainingRequests,
            long remainingTokens,
            long retryAfterSeconds,
            boolean degraded
    ) {}
}
