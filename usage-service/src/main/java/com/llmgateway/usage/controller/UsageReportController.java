package com.llmgateway.usage.controller;

import com.llmgateway.usage.domain.Pricing;
import com.llmgateway.usage.domain.UsageRecord;
import com.llmgateway.usage.repository.PricingRepository;
import com.llmgateway.usage.repository.UsageRecordRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class UsageReportController {

    private final UsageRecordRepository usageRecordRepository;
    private final PricingRepository pricingRepository;

    public UsageReportController(UsageRecordRepository usageRecordRepository, PricingRepository pricingRepository) {
        this.usageRecordRepository = usageRecordRepository;
        this.pricingRepository = pricingRepository;
    }

    @GetMapping("/reports/usage")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public UsageReportResponse getUsageReport(
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate fromDate = from != null ? from : today.withDayOfMonth(1);
        LocalDate toDate = to != null ? to : today;

        List<UsageRecord> records = usageRecordRepository.search(tenantId, model, fromDate, toDate);
        long totalRequests = records.stream().mapToLong(UsageRecord::getRequestCount).sum();
        long totalTokens = records.stream().mapToLong(UsageRecord::getTotalTokens).sum();
        long totalCacheHits = records.stream().mapToLong(UsageRecord::getCacheHits).sum();
        BigDecimal totalCost = records.stream()
                .map(UsageRecord::getCostUsd)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<UsageRow> rows = records.stream()
                .map(r -> new UsageRow(
                        r.getTenantId(), r.getModel(), r.getUsageDate(),
                        r.getRequestCount(), r.getPromptTokens(), r.getCompletionTokens(),
                        r.getTotalTokens(), r.getCostUsd(), r.getCacheHits(), r.getFallbackCount()
                ))
                .toList();

        return new UsageReportResponse(fromDate, toDate, totalRequests, totalTokens, totalCacheHits, totalCost, rows);
    }

    @GetMapping("/pricing")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public List<Pricing> listPricing() {
        return pricingRepository.findAll();
    }

    @PutMapping("/pricing")
    @PreAuthorize("hasRole('ADMIN')")
    public Pricing upsertPricing(@Valid @RequestBody UpsertPricingRequest req) {
        Pricing pricing = pricingRepository.findByProviderAndModel(req.provider(), req.model())
                .orElseGet(() -> new Pricing(req.provider(), req.model(), req.inputCostPer1kUsd(), req.outputCostPer1kUsd()));
        pricing.setInputCostPer1kUsd(req.inputCostPer1kUsd());
        pricing.setOutputCostPer1kUsd(req.outputCostPer1kUsd());
        return pricingRepository.save(pricing);
    }

    public record UpsertPricingRequest(
            @NotBlank String provider,
            @NotBlank String model,
            @NotNull @DecimalMin("0") BigDecimal inputCostPer1kUsd,
            @NotNull @DecimalMin("0") BigDecimal outputCostPer1kUsd
    ) {}

    public record UsageRow(
            UUID tenantId,
            String model,
            LocalDate usageDate,
            long requestCount,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            BigDecimal costUsd,
            long cacheHits,
            long fallbackCount
    ) {}

    public record UsageReportResponse(
            LocalDate from,
            LocalDate to,
            long totalRequests,
            long totalTokens,
            long totalCacheHits,
            BigDecimal totalCostUsd,
            List<UsageRow> breakdown
    ) {}
}
