package com.aulara.organization.dto.response;

import com.aulara.organization.domain.enums.BillingInterval;

import java.util.List;

/**
 * A tenant's in-product upgrade view (Phase I): where they are (current band, cadence), how full they
 * are (students used vs allowed, from the Phase-18 counter), and the full active band menu to move to.
 * This is what turns the enrollment growth gate's {@code 422 upgrade_required} into a real upgrade path.
 */
public record TenantPlansResponse(
        String currentBandCode,
        BillingInterval billingInterval,
        Integer studentsUsed,
        Integer studentsAllowed,
        List<PricingBandResponse> bands
) {
}
