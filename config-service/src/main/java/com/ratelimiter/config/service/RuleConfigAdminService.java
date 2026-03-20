package com.ratelimiter.config.service;

import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.common.dto.ConfigChangeEvent;
import com.ratelimiter.common.dto.ConfigChangeEvent.ChangeType;
import com.ratelimiter.config.model.RuleDocument;
import com.ratelimiter.config.repository.RuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RuleConfigAdminService {

    private static final String TOPIC_CONFIG = "rate-limit-config-changes";

    private final RuleRepository ruleRepository;
    private final KafkaTemplate<String, ConfigChangeEvent> kafkaTemplate;

    public RateLimitRule upsert(RateLimitRule rule) {
        RuleDocument doc = toDocument(rule);
        ruleRepository.save(doc);
        publishChange(ChangeType.UPSERT, rule, rule.getRuleId());
        log.info("Upserted rule: {}", rule.getRuleId());
        return rule;
    }

    public Optional<RateLimitRule> findById(String ruleId) {
        return ruleRepository.findById(ruleId).map(this::toDto);
    }

    public List<RateLimitRule> findAll() {
        return ruleRepository.findAll().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    public void delete(String ruleId) {
        ruleRepository.deleteById(ruleId);
        publishChange(ChangeType.DELETE, null, ruleId);
        log.info("Deleted rule: {}", ruleId);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void publishChange(ChangeType type, RateLimitRule rule, String ruleId) {
        ConfigChangeEvent event = ConfigChangeEvent.builder()
                .changeType(type)
                .rule(rule)
                .ruleId(ruleId)
                .timestamp(Instant.now())
                .build();
        kafkaTemplate.send(TOPIC_CONFIG, ruleId, event);
    }

    private RuleDocument toDocument(RateLimitRule rule) {
        return RuleDocument.builder()
                .ruleId(rule.getRuleId())
                .limitCount(rule.getLimitCount())
                .windowSeconds(rule.getWindowSeconds())
                .refillRatePerSecond(rule.getRefillRatePerSecond())
                .burstCapacity(rule.getBurstCapacity())
                .algorithm(rule.getAlgorithm())
                .failOpen(rule.isFailOpen())
                .build();
    }

    private RateLimitRule toDto(RuleDocument doc) {
        return RateLimitRule.builder()
                .ruleId(doc.getRuleId())
                .limitCount(doc.getLimitCount())
                .windowSeconds(doc.getWindowSeconds())
                .refillRatePerSecond(doc.getRefillRatePerSecond())
                .burstCapacity(doc.getBurstCapacity())
                .algorithm(doc.getAlgorithm())
                .failOpen(doc.isFailOpen())
                .build();
    }
}
