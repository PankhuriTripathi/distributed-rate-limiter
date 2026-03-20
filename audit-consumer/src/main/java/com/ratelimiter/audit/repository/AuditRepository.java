package com.ratelimiter.audit.repository;

import com.ratelimiter.audit.model.AuditDocument;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface AuditRepository extends MongoRepository<AuditDocument, String> {

    long countByClientKeyAndAllowedFalseAndTimestampAfter(String clientKey, Instant since);

    long countByClientKeyAndTimestampAfter(String clientKey, Instant since);

    List<AuditDocument> findTop100ByClientKeyOrderByTimestampDesc(String clientKey);

    /**
     * Aggregation: top denied clients in a time window.
     * Useful for detecting abuse patterns.
     */
    @Aggregation(pipeline = {
        "{ $match: { allowed: false, timestamp: { $gte: ?0 } } }",
        "{ $group: { _id: '$clientKey', deniedCount: { $sum: 1 } } }",
        "{ $sort: { deniedCount: -1 } }",
        "{ $limit: 20 }"
    })
    List<DenyCount> topDeniedClients(Instant since);

    interface DenyCount {
        String getId();
        long getDeniedCount();
    }
}
