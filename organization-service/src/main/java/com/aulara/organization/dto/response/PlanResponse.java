package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasPlan;

import java.util.List;

/** A plan and its bands (Phase F) — the operator's catalog view. */
public record PlanResponse(
        Long id,
        String code,
        Integer version,
        String name,
        boolean active,
        List<PlanBandResponse> bands
) {
    public static PlanResponse of(SaasPlan plan, List<PlanBand> bands) {
        return new PlanResponse(plan.getId(), plan.getCode(), plan.getVersion(), plan.getName(),
                plan.isActive(), bands.stream().map(PlanBandResponse::of).toList());
    }
}
