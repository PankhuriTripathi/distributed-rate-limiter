package com.ratelimiter.audit.consumer;

import com.ratelimiter.audit.model.AuditDocument;
import com.ratelimiter.audit.repository.AuditRepository;
import com.ratelimiter.common.dto.AuditEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Consumes from "rate-limit-audit" and writes to MongoDB.
 *
 * Uses manual acknowledgment (acks-mode = manual) so a document is only
 * committed as consumed once the MongoDB write succeeds. This prevents
 * silent data loss if Mongo is temporarily unavailable.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventConsumer {

    private final AuditRepository auditRepository;

    @KafkaListener(
            topics = "rate-limit-audit",
            groupId = "audit-consumer-group",
            containerFactory = "auditListenerContainerFactory"
    )
    public void consume(ConsumerRecord<String, AuditEvent> record, Acknowledgment ack) {
        AuditEvent event = record.value();
        try {
            AuditDocument doc = AuditDocument.builder()
                    .id(UUID.randomUUID().toString())
                    .clientKey(event.getClientKey())
                    .ruleId(event.getRuleId())
                    .allowed(event.isAllowed())
                    .remainingTokens(event.getRemainingTokens())
                    .requestPath(event.getRequestPath())
                    .requestMethod(event.getRequestMethod())
                    .timestamp(event.getTimestamp())
                    .build();

            auditRepository.save(doc);
            ack.acknowledge();

        } catch (Exception e) {
            // Log and do NOT acknowledge — Kafka will redeliver
            log.error("Failed to persist audit event for clientKey={}: {}",
                    event.getClientKey(), e.getMessage());
        }
    }
}
