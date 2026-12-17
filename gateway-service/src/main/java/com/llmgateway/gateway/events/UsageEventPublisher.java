package com.llmgateway.gateway.events;

import com.llmgateway.common.events.UsageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Publishes async usage events to Kafka keyed by tenantId.
 * Degrades gracefully (logs warning, never fails the LLM response) if Kafka is unavailable.
 */
@Service
public class UsageEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(UsageEventPublisher.class);

    private final KafkaTemplate<String, UsageEvent> kafkaTemplate;

    public UsageEventPublisher(KafkaTemplate<String, UsageEvent> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish(UsageEvent event) {
        try {
            kafkaTemplate.send(UsageEvent.TOPIC, event.tenantId().toString(), event)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.warn("Failed to publish UsageEvent {} for tenant {}: {}",
                                    event.eventId(), event.tenantId(), ex.getMessage());
                        }
                    });
        } catch (Exception ex) {
            log.warn("Kafka unavailable, dropping UsageEvent {} for tenant {}: {}",
                    event.eventId(), event.tenantId(), ex.getMessage());
        }
    }
}
