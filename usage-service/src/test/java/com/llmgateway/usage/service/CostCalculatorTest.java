package com.llmgateway.usage.service;

import com.llmgateway.usage.domain.Pricing;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CostCalculatorTest {

    private final CostCalculator calculator = new CostCalculator();

    @Test
    void calculatesPromptAndCompletionCost() {
        Pricing pricing = new Pricing("mock", "mock-gpt-4o", new BigDecimal("0.005000"), new BigDecimal("0.015000"));
        BigDecimal cost = calculator.calculateCostUsd(Optional.of(pricing), 2000, 1000, false);

        // (2 * 0.005) + (1 * 0.015) = 0.025000
        assertThat(cost).isEqualByComparingTo("0.025000");
    }

    @Test
    void returnsZeroCostOnCacheHit() {
        Pricing pricing = new Pricing("mock", "mock-gpt-4o", new BigDecimal("0.005000"), new BigDecimal("0.015000"));
        BigDecimal cost = calculator.calculateCostUsd(Optional.of(pricing), 2000, 1000, true);

        assertThat(cost).isEqualByComparingTo("0.000000");
    }

    @Test
    void returnsZeroCostWhenPricingMissing() {
        BigDecimal cost = calculator.calculateCostUsd(Optional.empty(), 500, 500, false);
        assertThat(cost).isEqualByComparingTo("0.000000");
    }
}
