package com.aulara.notification.service;

import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.stereotype.Component;

/**
 * Resolves the organization a notification is tagged with or a bell query is scoped to. Transitional:
 * external requests carry {@code X-Org-Id} (gateway-injected) and event consumers set the tenant
 * context from the event envelope; anything without a context falls back to the default org (#1).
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
