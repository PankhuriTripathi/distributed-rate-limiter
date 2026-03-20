package com.ratelimiter.audit.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Persisted audit record for every rate limit decision.
 *
 * Indexed on clientKey + timestamp to support:
 *   - "show me all denies for client X in the last hour"
 *   - "how many requests did route /api/pay receive today?"
 *
 * TTL index on timestamp auto-expires documents after 30 days,
 * keeping storage growth bounded — same principle as the IIR
 * inactivity-based purge in Pankhuri's work at Jio.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "audit_log")
public class AuditDocument {

    @Id
    private String id;

    @Indexed
    private String clientKey;

    @Indexed
    private String ruleId;

    private boolean allowed;
    private long remainingTokens;
    private String requestPath;
    private String requestMethod;

    // TTL index: MongoDB auto-deletes documents 30 days after this field
    @Indexed(expireAfterSeconds = 2_592_000)
    private Instant timestamp;
}
