package com.ratelimiter.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Result of a rate limit check. Carries enough info for the filter
 * to set response headers and for the Kafka audit event.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RateLimitResult {

    private boolean allowed;

    /** How many requests remain in the current window */
    private long remainingTokens;

    /** Epoch-second when the current window resets */
    private long resetAtEpochSecond;

    /** Which rule was applied */
    private String ruleId;

    /** The resolved client key used for the Redis lookup */
    private String clientKey;
}
