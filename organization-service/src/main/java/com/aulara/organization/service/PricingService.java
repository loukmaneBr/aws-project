package com.aulara.organization.service;

import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.dto.response.PricingBandResponse;
import com.aulara.organization.dto.response.TenantPlansResponse;
import com.aulara.organization.repository.PlanBandRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Read-only pricing views (Phase I): the public catalog for prospects and the in-product upgrade view
 * for a tenant. Both read the operator-managed band catalog from Phase F, so a price or cap change is
 * reflected here with no extra wiring. The public catalog touches no tenant data — {@code plan_bands} is
 * the global, non-RLS catalog — so it is safe on the unauthenticated {@code /api/public} surface.
 */
@Service
public class PricingService {

    private final PlanBandRepository bands;
    private final SaasSubscriptionService subscriptions;
    private final OrgUsageService usage;

    public PricingService(PlanBandRepository bands, SaasSubscriptionService subscriptions, OrgUsageService usage) {
        this.bands = bands;
        this.subscriptions = subscriptions;
        this.usage = usage;
    }

    /** The public price list: active bands only, in display order, ids withheld. */
    @Transactional(readOnly = true)
    public List<PricingBandResponse> publicCatalog() {
        return bands.findByActiveTrueOrderBySortOrderAsc().stream().map(PricingBandResponse::of).toList();
    }

    /** A tenant's current band + live usage + the active band menu to upgrade into. */
    @Transactional(readOnly = true)
    public TenantPlansResponse tenantPlans(long organizationId) {
        SaasSubscription subscription = subscriptions.requireByOrganization(organizationId);
        PlanBand current = subscriptions.bandOf(subscription);
        Integer allowed = subscriptions.findAllowance(organizationId).orElse(null);
        int used = usage.usedStudents(organizationId);
        List<PricingBandResponse> catalog = bands.findByActiveTrueOrderBySortOrderAsc().stream()
                .map(PricingBandResponse::of).toList();
        return new TenantPlansResponse(current.getCode(), subscription.getBillingInterval(), used, allowed, catalog);
    }
}
