package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.PlanBand;

import java.math.BigDecimal;

/** A price band as the platform console and the pricing surfaces see it (Phase F). */
public record PlanBandResponse(
        Long id,
        Long planId,
        String code,
        Integer maxActiveStudents,
        Integer maxActiveTeachers,
        BigDecimal monthlyPrice,
        BigDecimal annualPrice,
        String currency,
        Integer sortOrder,
        boolean active,
        boolean isDefault
) {
    public static PlanBandResponse of(PlanBand b) {
        return new PlanBandResponse(b.getId(), b.getPlanId(), b.getCode(), b.getMaxActiveStudents(),
                b.getMaxActiveTeachers(), b.getMonthlyPrice(), b.getAnnualPrice(), b.getCurrency(), b.getSortOrder(),
                b.isActive(), b.isDefault());
    }
}
