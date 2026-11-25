package com.aulara.user.service;

import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.stereotype.Component;

/**
 * Resolves the organization every query must be scoped to.
 *
 * <p><b>Transitional (Phase 03):</b> the gateway does not yet inject {@code X-Org-Id} (that lands
 * in Phase 04), and internal service-to-service calls carry no tenant context, so when
 * {@link TenantContext} is empty this falls back to the default organization (#1 — the existing
 * center). Once Phase 04 makes the org claim mandatory on authenticated requests, this fallback
 * narrows to the internal-call case and is revisited alongside per-request org enforcement.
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
