package com.llmgateway.usage.repository;

import com.llmgateway.usage.domain.Pricing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PricingRepository extends JpaRepository<Pricing, UUID> {
    Optional<Pricing> findByProviderAndModel(String provider, String model);
}
