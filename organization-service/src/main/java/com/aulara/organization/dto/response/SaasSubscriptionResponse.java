package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.BillingInterval;
import com.aulara.organization.domain.enums.SaasSubscriptionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A tenant's commercial subscription — what the centre pays Aulara, never a family's lesson pack. */
public record SaasSubscriptionResponse(
        Long organizationId,
        SaasSubscriptionStatus status,
        String bandCode,
        Integer maxActiveStudents,
        Integer maxActiveTeachers,
        BillingInterval billingInterval,
        BigDecimal monthlyPrice,
        BigDecimal annualPrice,
        String currency,
        BigDecimal introPrice,
        LocalDate introPriceUntil,
        LocalDate periodStart,
        LocalDate periodEnd,
        LocalDate trialEndsAt
) {
    public static SaasSubscriptionResponse of(SaasSubscription s, PlanBand band) {
        return new SaasSubscriptionResponse(s.getOrganizationId(), s.getStatus(),
                band != null ? band.getCode() : null,
                band != null ? band.getMaxActiveStudents() : null,
                band != null ? band.getMaxActiveTeachers() : null,
                s.getBillingInterval(),
                band != null ? band.getMonthlyPrice() : null,
                band != null ? band.getAnnualPrice() : null,
                band != null ? band.getCurrency() : null,
                s.getIntroPrice(), s.getIntroPriceUntil(),
                s.getPeriodStart(), s.getPeriodEnd(), s.getTrialEndsAt());
    }
}
