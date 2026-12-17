package com.llmgateway.gateway.controller;

import com.llmgateway.common.security.TenantContext;
import com.llmgateway.gateway.observability.AuditLogService;
import com.llmgateway.gateway.observability.AuditLogService.AuditLogEntry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/v1/audit-logs")
public class AuditLogController {

    private final AuditLogService auditLogService;

    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public Mono<List<AuditLogEntry>> listRecent(@RequestParam(defaultValue = "50") int limit,
                                                ServerWebExchange exchange) {
        TenantContext tenant = exchange.getAttribute(TenantContext.EXCHANGE_ATTRIBUTE);
        return auditLogService.findRecentByTenant(tenant.tenantId(), limit);
    }
}
