package com.ratelimiter.config.repository;

import com.ratelimiter.config.model.RuleDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RuleRepository extends MongoRepository<RuleDocument, String> {
}
