package com.aulara.common.security;

/**
 * Names of the trusted identity headers the API Gateway injects downstream after validating the JWT.
 * Domain services read these instead of parsing the token themselves.
 */
public final class SecurityHeaders {

    public static final String USER_ID = "X-User-Id";
    public static final String USER_ROLE = "X-User-Role";
    /** Comma-separated branch ids the caller is scoped to (Phase E); absent for org-wide/admin callers. */
    public static final String USER_BRANCHES = "X-User-Branches";
    /** Comma-separated capability names the caller holds (Phase K); absent for admins (who hold all). */
    public static final String USER_CAPABILITIES = "X-User-Capabilities";
    /** Token id (jti) of the validated JWT, forwarded so a service can revoke it on logout. */
    public static final String AUTH_JTI = "X-Auth-Jti";
    /**
     * Organization (tenant) id derived from the JWT's {@code org} claim. Injected by the gateway
     * from Phase 04 of BUILD_PLAN_V3 onward; like the other identity headers it is stripped from
     * client requests and must never be trusted from outside the gateway.
     */
    public static final String ORG_ID = "X-Org-Id";

    /**
     * H6: a gateway/service shared secret proving an {@code /internal/**} call originates from a trusted
     * sibling service, not from a direct network caller. Attached by {@code InternalKeyInterceptor} on
     * outgoing inter-service calls and verified by {@code InternalAuthFilter}. Never injected by the
     * gateway and never accepted from an external client — {@code /internal/**} is not a gateway route.
     */
    public static final String INTERNAL_KEY = "X-Internal-Key";

    /**
     * H6b: a gateway→service shared secret proving a request arrived through the API gateway (which
     * validated the JWT and injected the identity headers), not forged by a direct in-network caller.
     * The gateway injects it on every proxied request and strips any client-supplied value;
     * {@code IdentityFilter} and {@code PlatformAuthFilter} verify it before trusting the identity
     * headers. Inert until {@code aulara.gateway.shared-secret} is configured.
     */
    public static final String GATEWAY_KEY = "X-Gateway-Key";

    private SecurityHeaders() {
    }
}
