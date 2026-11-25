package com.aulara.organization.security;

/**
 * The platform-operator role. It lives <em>outside</em> tenant RBAC (it is not one of the tenant
 * {@code Role}s) and authorizes the cross-tenant provisioning API. From Phase 04 the gateway mints
 * this as a JWT role claim for bootstrap platform accounts and routes {@code /api/platform/**};
 * until then the endpoints are internal-only (reachable by callers that present the trusted role
 * header directly).
 */
public final class PlatformRole {

    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

    private PlatformRole() {
    }
}
