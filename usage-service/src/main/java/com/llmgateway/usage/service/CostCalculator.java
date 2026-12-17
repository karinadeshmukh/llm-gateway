package com.llmgateway.usage.service;

import com.llmgateway.usage.domain.Pricing;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

@Component
public class CostCalculator {

    private static final BigDecimal ONE_THOUSAND = BigDecimal.valueOf(1000);

    public BigDecimal calculateCostUsd(Optional<Pricing> pricingOpt,
                                       int promptTokens,
                                       int completionTokens,
                                       boolean cacheHit) {
        if (cacheHit || pricingOpt.isEmpty()) {
            return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        }
        Pricing p = pricingOpt.get();
        BigDecimal inputCost = BigDecimal.valueOf(promptTokens)
                .divide(ONE_THOUSAND, 6, RoundingMode.HALF_UP)
                .multiply(p.getInputCostPer1kUsd());
        BigDecimal outputCost = BigDecimal.valueOf(completionTokens)
                .divide(ONE_THOUSAND, 6, RoundingMode.HALF_UP)
                .multiply(p.getOutputCostPer1kUsd());
        return inputCost.add(outputCost).setScale(6, RoundingMode.HALF_UP);
    }
}
