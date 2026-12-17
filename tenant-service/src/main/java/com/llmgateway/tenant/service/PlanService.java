package com.llmgateway.tenant.service;

import com.llmgateway.tenant.domain.Plan;
import com.llmgateway.tenant.dto.PlanDtos.CreatePlanRequest;
import com.llmgateway.tenant.dto.PlanDtos.PlanResponse;
import com.llmgateway.tenant.exception.DuplicateResourceException;
import com.llmgateway.tenant.exception.ResourceNotFoundException;
import com.llmgateway.tenant.repository.PlanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PlanService {

    private final PlanRepository planRepository;

    public PlanService(PlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @Transactional
    public PlanResponse create(CreatePlanRequest req) {
        if (planRepository.existsByName(req.name())) {
            throw new DuplicateResourceException("Plan already exists: " + req.name());
        }
        Plan plan = new Plan(
                req.name(),
                req.rpmLimit(),
                req.tpmLimit(),
                req.monthlyTokenBudget(),
                req.monthlyCostBudgetUsd(),
                req.softLimitPct(),
                req.cacheTtlSeconds()
        );
        return toResponse(planRepository.save(plan));
    }

    @Transactional(readOnly = true)
    public List<PlanResponse> listAll() {
        return planRepository.findAll().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public PlanResponse getById(UUID id) {
        return toResponse(findEntity(id));
    }

    public Plan findEntity(UUID id) {
        return planRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Plan not found: " + id));
    }

    private PlanResponse toResponse(Plan p) {
        return new PlanResponse(
                p.getId(),
                p.getName(),
                p.getRpmLimit(),
                p.getTpmLimit(),
                p.getMonthlyTokenBudget(),
                p.getMonthlyCostBudgetUsd(),
                p.getSoftLimitPct(),
                p.getCacheTtlSeconds(),
                p.getCreatedAt(),
                p.getUpdatedAt()
        );
    }
}
