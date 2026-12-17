package com.llmgateway.gateway.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.llmgateway.common.error.ApiErrorResponse;
import com.llmgateway.common.security.TenantContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiKeyAuthWebFilter implements WebFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final TenantAuthClient tenantAuthClient;
    private final ObjectMapper objectMapper;

    public ApiKeyAuthWebFilter(TenantAuthClient tenantAuthClient, ObjectMapper objectMapper) {
        this.tenantAuthClient = tenantAuthClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (!path.startsWith("/v1/")) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            return unauthorized(exchange, "Missing or invalid Authorization header. Expected: Bearer <api-key>");
        }

        String rawKey = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (rawKey.isEmpty()) {
            return unauthorized(exchange, "API key must not be empty");
        }

        return tenantAuthClient.validate(rawKey)
                .flatMap(ctx -> {
                    if (!ctx.valid()) {
                        return unauthorized(exchange, "Invalid, expired, or revoked API key");
                    }
                    exchange.getAttributes().put(TenantContext.EXCHANGE_ATTRIBUTE, ctx);
                    return chain.filter(exchange);
                })
                .onErrorResume(ex -> unauthorized(exchange, "Authentication service unavailable"));
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        ApiErrorResponse error = ApiErrorResponse.of(message, "authentication_error", "invalid_api_key");
        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(error);
        } catch (JsonProcessingException e) {
            bytes = ("{\"error\":{\"message\":\"" + message + "\",\"type\":\"authentication_error\"}}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
