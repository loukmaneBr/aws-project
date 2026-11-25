package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.PlanBand;

import java.math.BigDecimal;

/**
 * One band as the pricing surfaces show it (Phase I) — the customer-facing menu entry. Deliberately
 * omits internal ids (band/plan id): a prospect or tenant sees the cap and the two prices, nothing more.
 */
public record PricingBandResponse(
        String code,
        Integer maxActiveStudents,
        Integer maxActiveTeachers,
        BigDecimal monthlyPrice,
        BigDecimal annualPrice,
        String currency,
        Integer sortOrder
) {
    public static PricingBandResponse of(PlanBand b) {
        return new PricingBandResponse(b.getCode(), b.getMaxActiveStudents(), b.getMaxActiveTeachers(),
                b.getMonthlyPrice(),
                b.getAnnualPrice(), b.getCurrency(), b.getSortOrder());
    }
}
