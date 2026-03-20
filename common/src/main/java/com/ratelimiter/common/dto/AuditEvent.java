package com.ratelimiter.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Published to Kafka topic "rate-limit-audit" on every gateway decision.
 * Consumed by audit-consumer and written to MongoDB.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditEvent {

    private String clientKey;
    private String ruleId;
    private boolean allowed;
    private long remainingTokens;
    private String requestPath;
    private String requestMethod;
    private Instant timestamp;
}
