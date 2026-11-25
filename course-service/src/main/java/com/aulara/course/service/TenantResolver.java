package com.aulara.course.service;

import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.stereotype.Component;

/**
 * Resolves the organization every query is scoped to.
 *
 * <p><b>Transitional:</b> external requests carry {@code X-Org-Id} (gateway, Phase 04); internal
 * service-to-service calls (session-service validating a course, headerless) carry none — until
 * those callers pass the org explicitly (their own later phases), this falls back to the default
 * organization (#1 — the existing center).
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
