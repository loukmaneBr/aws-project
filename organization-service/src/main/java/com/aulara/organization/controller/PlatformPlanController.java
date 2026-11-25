package com.aulara.organization.controller;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateBandRequest;
import com.aulara.organization.dto.request.EditBandRequest;
import com.aulara.organization.dto.response.PlanBandResponse;
import com.aulara.organization.dto.response.PlanResponse;
import com.aulara.organization.service.PlanAdminService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The platform operator's plan console (Phase F) — the plan catalog managed at runtime: create/edit
 * bands (caps + pricing), retire an unused band, and choose the trial default. A cap edit re-fans-out
 * the new allowance to subscribers; a price edit affects only future invoices.
 *
 * <p>Guarded wholesale by {@code PlatformAuthFilter}: everything under {@code /api/platform/**} requires
 * the PLATFORM_ADMIN role, and no tenant token can reach it.
 */
@RestController
@RequestMapping("/api/platform/plans")
public class PlatformPlanController {

    private final PlanAdminService plans;

    public PlatformPlanController(PlanAdminService plans) {
        this.plans = plans;
    }

    @GetMapping
    public List<PlanResponse> catalog() {
        return plans.catalog();
    }

    @PostMapping("/{planId}/bands")
    public PlanBandResponse createBand(@PathVariable Long planId,
                                       @Valid @RequestBody CreateBandRequest request,
                                       @RequestHeader(value = SecurityHeaders.USER_ID, required = false) String actor) {
        return PlanBandResponse.of(plans.createBand(planId, request, actor));
    }

    @PatchMapping("/bands/{bandId}")
    public PlanBandResponse editBand(@PathVariable Long bandId,
                                     @Valid @RequestBody EditBandRequest request,
                                     @RequestHeader(value = SecurityHeaders.USER_ID, required = false) String actor) {
        return PlanBandResponse.of(plans.editBand(bandId, request, actor));
    }

    @PostMapping("/bands/{bandId}/retire")
    public PlanBandResponse retireBand(@PathVariable Long bandId,
                                       @RequestHeader(value = SecurityHeaders.USER_ID, required = false) String actor) {
        return PlanBandResponse.of(plans.retireBand(bandId, actor));
    }

    @PostMapping("/bands/{bandId}/default")
    public PlanBandResponse setDefault(@PathVariable Long bandId,
                                       @RequestHeader(value = SecurityHeaders.USER_ID, required = false) String actor) {
        return PlanBandResponse.of(plans.setDefault(bandId, actor));
    }
}
