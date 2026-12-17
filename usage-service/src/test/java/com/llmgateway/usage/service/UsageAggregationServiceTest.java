package com.llmgateway.usage.service;

import com.llmgateway.common.events.UsageEvent;
import com.llmgateway.usage.domain.Pricing;
import com.llmgateway.usage.domain.ProcessedUsageEvent;
import com.llmgateway.usage.domain.UsageRecord;
import com.llmgateway.usage.repository.PricingRepository;
import com.llmgateway.usage.repository.ProcessedUsageEventRepository;
import com.llmgateway.usage.repository.UsageRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UsageAggregationServiceTest {

    @Mock private UsageRecordRepository usageRepo;
    @Mock private PricingRepository pricingRepo;
    @Mock private ProcessedUsageEventRepository processedRepo;

    private UsageAggregationService service;

    @BeforeEach
    void setUp() {
        service = new UsageAggregationService(usageRepo, pricingRepo, processedRepo, new CostCalculator());
    }

    @Test
    void aggregatesUsageAndRecordsEventIdForIdempotency() {
        UUID eventId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Instant occurred = Instant.parse("2026-12-17T10:00:00Z");
        UsageEvent event = new UsageEvent(
                eventId, tenantId, "acme", "mock", "mock-gpt-4o", "mock-gpt-4o",
                1000, 500, 1500, false, false, 45L, "SUCCESS", occurred
        );

        when(processedRepo.existsById(eventId)).thenReturn(false);
        when(pricingRepo.findByProviderAndModel("mock", "mock-gpt-4o"))
                .thenReturn(Optional.of(new Pricing("mock", "mock-gpt-4o", new BigDecimal("0.005000"), new BigDecimal("0.015000"))));
        UsageRecord record = new UsageRecord(tenantId, "mock-gpt-4o", LocalDate.of(2026, 12, 17));
        when(usageRepo.findByTenantIdAndModelAndUsageDate(tenantId, "mock-gpt-4o", LocalDate.of(2026, 12, 17)))
                .thenReturn(Optional.of(record));

        service.consume(event);

        assertThat(record.getRequestCount()).isEqualTo(1);
        assertThat(record.getTotalTokens()).isEqualTo(1500);
        assertThat(record.getCostUsd()).isEqualByComparingTo("0.012500");
        verify(processedRepo).save(any(ProcessedUsageEvent.class));
    }

    @Test
    void skipsDuplicateEventId() {
        UUID eventId = UUID.randomUUID();
        UsageEvent event = new UsageEvent(
                eventId, UUID.randomUUID(), "acme", "mock", "mock-gpt-4o", "mock-gpt-4o",
                100, 50, 150, false, false, 10L, "SUCCESS", Instant.now()
        );

        when(processedRepo.existsById(eventId)).thenReturn(true);

        service.consume(event);

        verify(usageRepo, never()).save(any());
    }
}
