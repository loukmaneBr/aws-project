package com.aulara.common.security;

import com.aulara.common.observability.LogFields;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Reads the gateway-injected {@code X-User-Id} / {@code X-User-Role} / {@code X-User-Branches} /
 * {@code X-Org-Id} headers into {@link CurrentUserContext} and {@link TenantContext} for the duration
 * of the request, then clears both. Also mirrors the ids into the MDC ({@code userId} / {@code orgId})
 * so every log line names its actor and tenant. Performs no JWT validation — downstream services trust
 * the gateway. Registered automatically by {@code AularaCommonAutoConfiguration}.
 */
public class IdentityFilter extends OncePerRequestFilter {

    private static final String INTERNAL_PREFIX = "/internal/";

    private final byte[] gatewaySecret;   // empty => gateway-trust disabled (legacy behaviour)
    private final byte[] internalSecret;  // empty => an internal key is not accepted as a trust signal

    public IdentityFilter() {
        this("", "");
    }

    public IdentityFilter(String gatewaySecret, String internalSecret) {
        this.gatewaySecret = toBytes(gatewaySecret);
        this.internalSecret = toBytes(internalSecret);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            // H6b: only trust gateway-injected identity headers when the request is proven to come through
            // the gateway (valid X-Gateway-Key) or from a sibling service (valid X-Internal-Key). With no
            // gateway secret configured this is always true (legacy behaviour); otherwise an untrusted
            // request is processed with NO identity, so protected endpoints reject it.
            if (trusts(request)) {
                String idHeader = request.getHeader(SecurityHeaders.USER_ID);
                String roleHeader = request.getHeader(SecurityHeaders.USER_ROLE);
                if (idHeader != null && !idHeader.isBlank() && roleHeader != null && !roleHeader.isBlank()) {
                    Role role = Role.from(roleHeader);
                    if (role != null) {
                        try {
                            Long userId = Long.valueOf(idHeader.trim());
                            Set<Long> branches = parseBranches(request.getHeader(SecurityHeaders.USER_BRANCHES));
                            Set<Capability> capabilities =
                                    parseCapabilities(request.getHeader(SecurityHeaders.USER_CAPABILITIES));
                            CurrentUserContext.set(new CurrentUser(userId, role, branches, capabilities));
                            MDC.put(LogFields.USER_ID, userId.toString());
                        } catch (NumberFormatException ex) {
                            // Malformed id header: leave no identity; protected endpoints will reject.
                        }
                    }
                }
                String orgHeader = request.getHeader(SecurityHeaders.ORG_ID);
                if (orgHeader != null && !orgHeader.isBlank()) {
                    try {
                        Long orgId = Long.valueOf(orgHeader.trim());
                        TenantContext.set(orgId);
                        MDC.put(LogFields.ORG_ID, orgId.toString());
                    } catch (NumberFormatException ex) {
                        // Malformed org header: leave no tenant context; org-scoped code will reject.
                    }
                }
            }
            chain.doFilter(request, response);
        } finally {
            CurrentUserContext.clear();
            TenantContext.clear();
            MDC.remove(LogFields.USER_ID);
            MDC.remove(LogFields.ORG_ID);
        }
    }

    /**
     * H6b: whether this request's gateway-injected identity headers may be trusted. With no gateway
     * secret configured, always (legacy). Otherwise trusted iff a valid gateway key is present (came
     * through the gateway) or a valid internal key is present (came from a sibling service). An
     * {@code /internal/**} path is guarded by {@code InternalAuthFilter} and is not gated here.
     */
    private boolean trusts(HttpServletRequest request) {
        if (gatewaySecret.length == 0) {
            return true;
        }
        String path = request.getRequestURI();
        if (path != null && path.startsWith(INTERNAL_PREFIX)) {
            return true;
        }
        return matches(request.getHeader(SecurityHeaders.GATEWAY_KEY), gatewaySecret)
                || matches(request.getHeader(SecurityHeaders.INTERNAL_KEY), internalSecret);
    }

    private static boolean matches(String presented, byte[] secret) {
        return secret.length > 0 && presented != null
                && MessageDigest.isEqual(secret, presented.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] toBytes(String secret) {
        return (secret == null || secret.isBlank()) ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
    }

    /** Parses the comma-separated {@code X-User-Branches} header into ids; tolerant of blanks/garbage. */
    private static Set<Long> parseBranches(String header) {
        if (header == null || header.isBlank()) {
            return Set.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : header.split(",")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                try {
                    ids.add(Long.valueOf(s));
                } catch (NumberFormatException ignored) {
                    // skip a malformed id rather than fail the whole request
                }
            }
        }
        return ids;
    }

    /** Parses the comma-separated {@code X-User-Capabilities} header; unknown/blank names are skipped. */
    private static Set<Capability> parseCapabilities(String header) {
        if (header == null || header.isBlank()) {
            return Set.of();
        }
        Set<Capability> capabilities = new LinkedHashSet<>();
        for (String part : header.split(",")) {
            Capability capability = Capability.from(part);
            if (capability != null) {
                capabilities.add(capability);
            }
        }
        return capabilities;
    }
}
