package com.aulara.session.service;

import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.stereotype.Component;

/**
 * Resolves the organization every query is scoped to.
 *
 * <p><b>Transitional:</b> external requests carry {@code X-Org-Id} (gateway); internal
 * service-to-service calls carry none, so this falls back to the default organization (#1) until
 * those callers pass the org explicitly (their later phases).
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
