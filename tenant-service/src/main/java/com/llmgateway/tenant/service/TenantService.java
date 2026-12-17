package com.llmgateway.tenant.service;

import com.llmgateway.tenant.domain.Plan;
import com.llmgateway.tenant.domain.Tenant;
import com.llmgateway.tenant.dto.TenantDtos.CreateTenantRequest;
import com.llmgateway.tenant.dto.TenantDtos.TenantResponse;
import com.llmgateway.tenant.dto.TenantDtos.UpdateTenantRequest;
import com.llmgateway.tenant.exception.DuplicateResourceException;
import com.llmgateway.tenant.exception.ResourceNotFoundException;
import com.llmgateway.tenant.repository.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class TenantService {

    private final TenantRepository tenantRepository;
    private final PlanService planService;

    public TenantService(TenantRepository tenantRepository, PlanService planService) {
        this.tenantRepository = tenantRepository;
        this.planService = planService;
    }

    @Transactional
    public TenantResponse create(CreateTenantRequest req) {
        if (tenantRepository.existsByName(req.name())) {
            throw new DuplicateResourceException("Tenant already exists: " + req.name());
        }
        Plan plan = planService.findEntity(req.planId());
        Tenant tenant = new Tenant(req.name(), plan, req.promptLoggingEnabled(), req.alertWebhookUrl());
        return toResponse(tenantRepository.save(tenant));
    }

    @Transactional(readOnly = true)
    public List<TenantResponse> listAll() {
        return tenantRepository.findAllWithPlan().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public TenantResponse getById(UUID id) {
        Tenant tenant = tenantRepository.findByIdWithPlan(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found: " + id));
        return toResponse(tenant);
    }

    @Transactional
    public TenantResponse update(UUID id, UpdateTenantRequest req) {
        Tenant tenant = tenantRepository.findByIdWithPlan(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found: " + id));

        if (req.name() != null && !req.name().isBlank() && !req.name().equals(tenant.getName())) {
            if (tenantRepository.existsByName(req.name())) {
                throw new DuplicateResourceException("Tenant already exists: " + req.name());
            }
            tenant.setName(req.name());
        }
        if (req.status() != null) {
            tenant.setStatus(req.status());
        }
        if (req.planId() != null) {
            tenant.setPlan(planService.findEntity(req.planId()));
        }
        if (req.promptLoggingEnabled() != null) {
            tenant.setPromptLoggingEnabled(req.promptLoggingEnabled());
        }
        if (req.alertWebhookUrl() != null) {
            tenant.setAlertWebhookUrl(req.alertWebhookUrl());
        }
        return toResponse(tenantRepository.save(tenant));
    }

    public Tenant findEntity(UUID id) {
        return tenantRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant not found: " + id));
    }

    private TenantResponse toResponse(Tenant t) {
        return new TenantResponse(
                t.getId(),
                t.getName(),
                t.getStatus(),
                t.getPlan().getId(),
                t.getPlan().getName(),
                t.isPromptLoggingEnabled(),
                t.getAlertWebhookUrl(),
                t.getCreatedAt(),
                t.getUpdatedAt()
        );
    }
}
