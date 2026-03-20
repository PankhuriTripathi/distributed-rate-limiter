package com.ratelimiter.gateway.service;

import com.ratelimiter.common.dto.RateLimitResult;
import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.common.enums.RateLimitAlgorithm;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Dispatches rate limit checks to the correct Lua script based on the rule's algorithm.
 * Also handles the Redis-down fallback (fail-open / fail-closed) and emits
 * Micrometer counters for Prometheus scraping.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimiterService {

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> slidingWindowScript;
    private final DefaultRedisScript<List> tokenBucketScript;
    private final MeterRegistry meterRegistry;

    private static final String KEY_PREFIX = "ratelimit";

    public RateLimitResult evaluate(String clientKey, RateLimitRule rule) {
        try {
            return switch (rule.getAlgorithm()) {
                case SLIDING_WINDOW -> evaluateSlidingWindow(clientKey, rule);
                case TOKEN_BUCKET   -> evaluateTokenBucket(clientKey, rule);
            };
        } catch (Exception e) {
            log.warn("Redis unavailable for key={}, failOpen={}: {}",
                    clientKey, rule.isFailOpen(), e.getMessage());
            recordFallback(clientKey, rule);
            // Honour the fail-open / fail-closed policy from the rule
            return RateLimitResult.builder()
                    .allowed(rule.isFailOpen())
                    .remainingTokens(rule.isFailOpen() ? 1 : 0)
                    .resetAtEpochSecond(Instant.now().getEpochSecond() + rule.getWindowSeconds())
                    .ruleId(rule.getRuleId())
                    .clientKey(clientKey)
                    .build();
        }
    }

    // -------------------------------------------------------------------------
    // Sliding window
    // -------------------------------------------------------------------------

    private RateLimitResult evaluateSlidingWindow(String clientKey, RateLimitRule rule) {
        String redisKey    = buildKey("sw", clientKey, rule.getRuleId());
        long nowMs         = Instant.now().toEpochMilli();
        long windowMs      = (long) rule.getWindowSeconds() * 1000;
        String requestId   = UUID.randomUUID().toString();

        List<Long> result = redisTemplate.execute(
                slidingWindowScript,
                List.of(redisKey),
                String.valueOf(nowMs),
                String.valueOf(windowMs),
                String.valueOf(rule.getLimitCount()),
                requestId
        );

        boolean allowed      = result.get(0) == 1L;
        long remaining       = result.get(1);
        long resetEpochSec   = (nowMs + windowMs) / 1000;

        recordDecision(clientKey, rule, allowed);

        return RateLimitResult.builder()
                .allowed(allowed)
                .remainingTokens(remaining)
                .resetAtEpochSecond(resetEpochSec)
                .ruleId(rule.getRuleId())
                .clientKey(clientKey)
                .build();
    }

    // -------------------------------------------------------------------------
    // Token bucket
    // -------------------------------------------------------------------------

    private RateLimitResult evaluateTokenBucket(String clientKey, RateLimitRule rule) {
        String redisKey  = buildKey("tb", clientKey, rule.getRuleId());
        long nowMs       = Instant.now().toEpochMilli();

        List<Long> result = redisTemplate.execute(
                tokenBucketScript,
                List.of(redisKey),
                String.valueOf(nowMs),
                String.valueOf(rule.getRefillRatePerSecond()),
                String.valueOf(rule.getBurstCapacity()),
                "1"   // tokens consumed per request
        );

        boolean allowed    = result.get(0) == 1L;
        long remaining     = result.get(1);
        long refillSeconds = (long) Math.ceil(
                (double) rule.getBurstCapacity() / rule.getRefillRatePerSecond());

        recordDecision(clientKey, rule, allowed);

        return RateLimitResult.builder()
                .allowed(allowed)
                .remainingTokens(remaining)
                .resetAtEpochSecond(Instant.now().getEpochSecond() + refillSeconds)
                .ruleId(rule.getRuleId())
                .clientKey(clientKey)
                .build();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private String buildKey(String algorithm, String clientKey, String ruleId) {
        // e.g. "ratelimit:sw:apikey:my-key:default"
        return KEY_PREFIX + ":" + algorithm + ":" + clientKey + ":" + ruleId;
    }

    private void recordDecision(String clientKey, RateLimitRule rule, boolean allowed) {
        Counter.builder("ratelimit.decisions")
                .tag("clientKey", sanitizeTag(clientKey))
                .tag("ruleId", rule.getRuleId())
                .tag("algorithm", rule.getAlgorithm().name())
                .tag("result", allowed ? "allow" : "deny")
                .register(meterRegistry)
                .increment();
    }

    private void recordFallback(String clientKey, RateLimitRule rule) {
        Counter.builder("ratelimit.fallback")
                .tag("clientKey", sanitizeTag(clientKey))
                .tag("policy", rule.isFailOpen() ? "open" : "closed")
                .register(meterRegistry)
                .increment();
    }

    /** Truncate long keys to avoid Prometheus cardinality explosion */
    private String sanitizeTag(String clientKey) {
        return clientKey.length() > 64 ? clientKey.substring(0, 64) : clientKey;
    }
}
