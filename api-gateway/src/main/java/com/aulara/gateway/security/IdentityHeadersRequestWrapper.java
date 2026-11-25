package com.aulara.gateway.security;

import com.aulara.common.security.SecurityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.http.HttpHeaders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Presents the request to downstream services with a trusted identity:
 * <ul>
 *   <li>{@code X-User-Id} / {@code X-User-Role} / {@code X-Org-Id} / {@code X-Auth-Jti} /
 *       {@code X-User-Branches} are set from the validated JWT — or removed when null — so a client can
 *       never spoof them by sending their own (stripped even on the open login path);</li>
 *   <li>the {@code Authorization} header is not forwarded (the token stops at the gateway).</li>
 * </ul>
 */
public class IdentityHeadersRequestWrapper extends HttpServletRequestWrapper {

    private final String userId;   // nullable
    private final String role;     // nullable
    private final String orgId;    // nullable — tenant id from the org claim (absent for platform/legacy)
    private final String jti;          // nullable — token id, for logout revocation
    private final String branches;     // nullable — comma-separated branch ids the caller is scoped to (Phase E)
    private final String capabilities; // nullable — comma-separated capability names the caller holds (Phase K)
    private final String gatewayKey;   // nullable — H6b gateway→service secret, injected (and client value stripped)

    public IdentityHeadersRequestWrapper(HttpServletRequest request, String userId, String role,
                                         String orgId, String jti, String branches, String capabilities,
                                         String gatewayKey) {
        super(request);
        this.userId = userId;
        this.role = role;
        this.orgId = orgId;
        this.jti = jti;
        this.branches = branches;
        this.capabilities = capabilities;
        this.gatewayKey = gatewayKey;
    }

    /** Convenience for a caller with a branch scope + capabilities but no gateway key configured. */
    public IdentityHeadersRequestWrapper(HttpServletRequest request, String userId, String role,
                                         String orgId, String jti, String branches, String capabilities) {
        this(request, userId, role, orgId, jti, branches, capabilities, null);
    }

    /** Convenience for a caller with a branch scope but no capabilities (or a pre-Phase-K caller). */
    public IdentityHeadersRequestWrapper(HttpServletRequest request, String userId, String role,
                                         String orgId, String jti, String branches) {
        this(request, userId, role, orgId, jti, branches, null, null);
    }

    /** Convenience for paths that carry no branch scope / capabilities (public/open, or a caller with none). */
    public IdentityHeadersRequestWrapper(HttpServletRequest request, String userId, String role,
                                         String orgId, String jti) {
        this(request, userId, role, orgId, jti, null, null, null);
    }

    private static boolean managed(String name) {
        return SecurityHeaders.USER_ID.equalsIgnoreCase(name)
                || SecurityHeaders.USER_ROLE.equalsIgnoreCase(name)
                || SecurityHeaders.ORG_ID.equalsIgnoreCase(name)
                || SecurityHeaders.AUTH_JTI.equalsIgnoreCase(name)
                || SecurityHeaders.USER_BRANCHES.equalsIgnoreCase(name)
                || SecurityHeaders.USER_CAPABILITIES.equalsIgnoreCase(name)
                // H6b: always managed so a client can never forge the gateway key (injected only here).
                || SecurityHeaders.GATEWAY_KEY.equalsIgnoreCase(name)
                || HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name);
    }

    private String managedValue(String name) {
        if (SecurityHeaders.USER_ID.equalsIgnoreCase(name)) {
            return userId;
        }
        if (SecurityHeaders.USER_ROLE.equalsIgnoreCase(name)) {
            return role;
        }
        if (SecurityHeaders.ORG_ID.equalsIgnoreCase(name)) {
            return orgId;
        }
        if (SecurityHeaders.AUTH_JTI.equalsIgnoreCase(name)) {
            return jti;
        }
        if (SecurityHeaders.USER_BRANCHES.equalsIgnoreCase(name)) {
            return branches;
        }
        if (SecurityHeaders.USER_CAPABILITIES.equalsIgnoreCase(name)) {
            return capabilities;
        }
        if (SecurityHeaders.GATEWAY_KEY.equalsIgnoreCase(name)) {
            return gatewayKey;
        }
        return null; // Authorization is always stripped
    }

    @Override
    public String getHeader(String name) {
        if (managed(name)) {
            return managedValue(name);
        }
        return super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        if (managed(name)) {
            String value = managedValue(name);
            return value == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(value));
        }
        return super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        List<String> names = new ArrayList<>();
        Enumeration<String> original = super.getHeaderNames();
        while (original.hasMoreElements()) {
            String name = original.nextElement();
            if (!managed(name)) {
                names.add(name);
            }
        }
        if (userId != null) {
            names.add(SecurityHeaders.USER_ID);
        }
        if (role != null) {
            names.add(SecurityHeaders.USER_ROLE);
        }
        if (orgId != null) {
            names.add(SecurityHeaders.ORG_ID);
        }
        if (jti != null) {
            names.add(SecurityHeaders.AUTH_JTI);
        }
        if (branches != null) {
            names.add(SecurityHeaders.USER_BRANCHES);
        }
        if (capabilities != null) {
            names.add(SecurityHeaders.USER_CAPABILITIES);
        }
        if (gatewayKey != null) {
            names.add(SecurityHeaders.GATEWAY_KEY);
        }
        return Collections.enumeration(names);
    }
}
