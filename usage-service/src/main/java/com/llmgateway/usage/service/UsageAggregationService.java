package com.llmgateway.usage.service;

import com.llmgateway.common.events.UsageEvent;
import com.llmgateway.usage.domain.Pricing;
import com.llmgateway.usage.domain.ProcessedUsageEvent;
import com.llmgateway.usage.domain.UsageRecord;
import com.llmgateway.usage.repository.PricingRepository;
import com.llmgateway.usage.repository.ProcessedUsageEventRepository;
import com.llmgateway.usage.repository.UsageRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

@Service
public class UsageAggregationService {

    private static final Logger log = LoggerFactory.getLogger(UsageAggregationService.class);

    private final UsageRecordRepository usageRecordRepository;
    private final PricingRepository pricingRepository;
    private final ProcessedUsageEventRepository processedEventRepository;
    private final CostCalculator costCalculator;

    public UsageAggregationService(UsageRecordRepository usageRecordRepository,
                                   PricingRepository pricingRepository,
                                   ProcessedUsageEventRepository processedEventRepository,
                                   CostCalculator costCalculator) {
        this.usageRecordRepository = usageRecordRepository;
        this.pricingRepository = pricingRepository;
        this.processedEventRepository = processedEventRepository;
        this.costCalculator = costCalculator;
    }

    @KafkaListener(topics = UsageEvent.TOPIC, groupId = "usage-service")
    @Transactional
    public void consume(UsageEvent event) {
        if (event.eventId() != null && processedEventRepository.existsById(event.eventId())) {
            log.debug("Skipping duplicate UsageEvent {}", event.eventId());
            return;
        }

        LocalDate usageDate = event.occurredAt().atZone(ZoneOffset.UTC).toLocalDate();
        String model = event.modelServed() != null ? event.modelServed() : event.modelRequested();

        Optional<Pricing> pricing = pricingRepository.findByProviderAndModel(event.provider(), model);
        BigDecimal cost = costCalculator.calculateCostUsd(
                pricing, event.promptTokens(), event.completionTokens(), event.cacheHit()
        );

        UsageRecord record = usageRecordRepository
                .findByTenantIdAndModelAndUsageDate(event.tenantId(), model, usageDate)
                .orElseGet(() -> new UsageRecord(event.tenantId(), model, usageDate));

        record.addUsage(
                event.promptTokens(),
                event.completionTokens(),
                event.totalTokens(),
                cost,
                event.cacheHit(),
                event.fallbackUsed()
        );
        usageRecordRepository.save(record);

        if (event.eventId() != null) {
            processedEventRepository.save(new ProcessedUsageEvent(event.eventId()));
        }
    }
}
