package com.llmgateway.gateway.resilience;

import com.llmgateway.common.openai.ChatCompletionRequest;
import com.llmgateway.common.openai.ChatCompletionResponse;
import com.llmgateway.gateway.config.GatewayProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class FallbackPolicy {

    private final Map<String, List<String>> fallbackChains;

    public FallbackPolicy(GatewayProperties properties) {
        this.fallbackChains = properties.resilience() != null && properties.resilience().fallbackChains() != null
                ? properties.resilience().fallbackChains()
                : Map.of();
    }

    public List<String> candidateModels(String primaryModel) {
        List<String> candidates = new ArrayList<>();
        candidates.add(primaryModel);
        List<String> configured = fallbackChains.get(primaryModel);
        if (configured != null) {
            for (String m : configured) {
                if (!candidates.contains(m)) {
                    candidates.add(m);
                }
            }
        }
        return candidates;
    }

    public ChatCompletionResponse degradedResponse(String requestedModel) {
        return new ChatCompletionResponse(
                "chatcmpl-degraded-" + UUID.randomUUID().toString().substring(0, 8),
                "chat.completion",
                Instant.now().getEpochSecond(),
                "degraded-fallback",
                List.of(new ChatCompletionResponse.Choice(
                        0,
                        new ChatCompletionRequest.ChatMessage(
                                "assistant",
                                "Service temporarily degraded: upstream providers for '" + requestedModel + "' are unavailable."
                        ),
                        "stop"
                )),
                new ChatCompletionResponse.Usage(0, 0, 0)
        );
    }
}
