package com.ratelimiter.config.model;

import com.ratelimiter.common.enums.RateLimitAlgorithm;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Persisted representation of a rate limit rule in MongoDB.
 * The ruleId doubles as the document _id so upserts are idempotent.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "rate_limit_rules")
public class RuleDocument {

    @Id
    private String ruleId;

    private int limitCount;
    private int windowSeconds;
    private int refillRatePerSecond;
    private int burstCapacity;
    private RateLimitAlgorithm algorithm;
    private boolean failOpen;

    @LastModifiedDate
    private Instant updatedAt;
}
