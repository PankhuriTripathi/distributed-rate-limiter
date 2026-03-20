package com.ratelimiter.gateway.kafka;

import com.ratelimiter.common.dto.ConfigChangeEvent;
import com.ratelimiter.gateway.service.RuleConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Listens on "rate-limit-config-changes" and updates the in-memory rule map
 * in RuleConfigService without restarting the gateway.
 *
 * Every running gateway instance has this listener — so a single admin API call
 * propagates the change to all instances within the Kafka consumer lag window
 * (typically < 100ms on a local cluster, < 1s in production).
 *
 * This is the same pattern used in the ESG project: configuration-driven
 * routing without service restarts.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConfigChangeListener {

    private final RuleConfigService ruleConfigService;

    @KafkaListener(
            topics = "rate-limit-config-changes",
            groupId = "gateway-config-reload",
            containerFactory = "configChangeListenerContainerFactory"
    )
    public void onConfigChange(ConfigChangeEvent event) {
        log.info("Received config change: type={} ruleId={}", event.getChangeType(), event.getRuleId());

        switch (event.getChangeType()) {
            case UPSERT -> ruleConfigService.reload(event.getRule());
            case DELETE -> ruleConfigService.remove(event.getRuleId());
            default     -> log.warn("Unknown change type: {}", event.getChangeType());
        }
    }
}
