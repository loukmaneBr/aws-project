package com.aulara.subscription.service;

import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.stereotype.Component;

/**
 * Resolves the organization every query is scoped to. Transitional: external requests carry
 * {@code X-Org-Id}; internal service-to-service calls fall back to the default organization (#1).
 */
@Component
public class TenantResolver {

    private final TenantFallbackPolicy fallback;

    public TenantResolver(TenantFallbackPolicy fallback) {
        this.fallback = fallback;
    }

    // M1: a missing tenant fails closed in prod (TenantFallbackPolicy); the default-org fallback
    // applies only under an explicit dev/test profile.
    public long orgId() {
        return fallback.resolve(TenantContext.orgIdOrNull());
    }
}
