package com.llmgateway.gateway.provider;

import com.llmgateway.gateway.exception.UnsupportedModelException;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ProviderRouter {

    private final List<LlmProvider> providers;

    public ProviderRouter(List<LlmProvider> providers) {
        this.providers = providers;
    }

    public LlmProvider resolve(String model) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Field 'model' is required");
        }
        return providers.stream()
                .filter(p -> p.supports(model))
                .findFirst()
                .orElseThrow(() -> new UnsupportedModelException(model));
    }
}
