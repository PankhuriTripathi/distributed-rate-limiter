package com.ratelimiter.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Published to Kafka topic "rate-limit-config-changes" whenever a rule
 * is created, updated, or deleted via the admin REST API.
 *
 * Lives in common so both config-service (producer) and
 * gateway-core (consumer) can reference it without a circular dependency.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConfigChangeEvent {

    public enum ChangeType { UPSERT, DELETE }

    private ChangeType changeType;
    private RateLimitRule rule;   // null on DELETE
    private String ruleId;        // always set
    private Instant timestamp;
}
