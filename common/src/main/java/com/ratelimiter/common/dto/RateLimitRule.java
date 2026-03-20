package com.ratelimiter.common.dto;

import com.ratelimiter.common.enums.RateLimitAlgorithm;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Defines the rate limit rule for a given client key or route.
 * Loaded from config-service and cached in-memory in gateway-core.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateLimitRule {

    /** Unique identifier for this rule, e.g. "default", "tenant:acme", "route:/api/pay" */
    private String ruleId;

    /** Max allowed requests within the window */
    private int limitCount;

    /** Window duration in seconds (used by SLIDING_WINDOW) */
    private int windowSeconds;

    /** Refill rate per second (used by TOKEN_BUCKET) */
    private int refillRatePerSecond;

    /** Max burst capacity (used by TOKEN_BUCKET) */
    private int burstCapacity;

    private RateLimitAlgorithm algorithm;

    /**
     * Fail-open = allow requests when Redis is unreachable.
     * Fail-closed = deny. Set false for critical routes (auth, payments).
     */
    @Builder.Default
    private boolean failOpen = true;
}
