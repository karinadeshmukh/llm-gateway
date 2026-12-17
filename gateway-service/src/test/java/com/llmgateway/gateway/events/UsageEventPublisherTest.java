package com.llmgateway.gateway.events;

import com.llmgateway.common.events.UsageEvent;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UsageEventPublisherTest {

    @Test
    @SuppressWarnings("unchecked")
    void dropsEventGracefullyWhenKafkaIsUnavailable() {
        KafkaTemplate<String, UsageEvent> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Broker unavailable"));

        UsageEventPublisher publisher = new UsageEventPublisher(kafkaTemplate);
        UsageEvent event = new UsageEvent(
                UUID.randomUUID(), UUID.randomUUID(), "acme", "mock", "mock-gpt-4o", "mock-gpt-4o",
                10, 20, 30, false, false, 15L, "SUCCESS", Instant.now()
        );

        assertThatCode(() -> publisher.publish(event)).doesNotThrowAnyException();
    }
}
