package com.ratelimiter.gateway.service;

import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.common.enums.RateLimitAlgorithm;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds rate limit rules in a ConcurrentHashMap for O(1) lock-free reads.
 *
 * Rules are loaded at startup with sensible defaults and can be reloaded
 * at runtime via reload(RateLimitRule) — called by the Kafka config-change
 * listener so every gateway instance picks up new rules without restarting.
 *
 * Rule resolution order:
 *   1. Exact client key match  (e.g. "apikey:my-key")
 *   2. Route-level match       (e.g. "route:/api/pay")
 *   3. Default rule            (key = "default")
 */
@Slf4j
@Service
public class RuleConfigService {

    private final ConcurrentHashMap<String, RateLimitRule> rules = new ConcurrentHashMap<>();

    @PostConstruct
    public void loadDefaults() {
        // Default rule — applies to any client that doesn't match a specific rule
        rules.put("default", RateLimitRule.builder()
                .ruleId("default")
                .algorithm(RateLimitAlgorithm.SLIDING_WINDOW)
                .limitCount(100)
                .windowSeconds(60)
                .failOpen(true)
                .build());

        // Example: stricter rule for a payment route
        rules.put("route:/api/pay", RateLimitRule.builder()
                .ruleId("route:/api/pay")
                .algorithm(RateLimitAlgorithm.TOKEN_BUCKET)
                .refillRatePerSecond(5)
                .burstCapacity(10)
                .failOpen(false)   // fail-closed: deny on Redis outage
                .build());

        log.info("Loaded {} default rate limit rules", rules.size());
    }

    /**
     * Resolve the most specific rule for a given client key and request path.
     */
    public RateLimitRule resolve(String clientKey, String requestPath) {
        // 1. exact client key
        if (rules.containsKey(clientKey)) {
            return rules.get(clientKey);
        }
        // 2. route-level
        String routeKey = "route:" + requestPath;
        if (rules.containsKey(routeKey)) {
            return rules.get(routeKey);
        }
        // 3. default
        return rules.get("default");
    }

    /**
     * Hot-reload a rule. Called by the Kafka listener on config change events.
     */
    public void reload(RateLimitRule rule) {
        rules.put(rule.getRuleId(), rule);
        log.info("Hot-reloaded rule: {}", rule.getRuleId());
    }

    public void remove(String ruleId) {
        rules.remove(ruleId);
        log.info("Removed rule: {}", ruleId);
    }
}
