package com.aulara.common.security;

import com.aulara.common.error.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * H6 — application-layer defense-in-depth for the {@code /internal/**} surface (purge, export, email,
 * provisioning, entitlement, stats). Those endpoints are service-to-service only (never a gateway
 * route) and previously had <b>no</b> auth, so protection rested entirely on network topology — a
 * compromised sibling, an SSRF primitive, or a forgotten port override was total cross-tenant
 * compromise, including a destructive {@code DELETE /internal/purge}.
 *
 * <p>When a shared secret is configured ({@code aulara.internal.shared-secret}, from the
 * {@code AULARA_INTERNAL_SHARED_SECRET} env var in deployed envs) this filter requires every
 * {@code /internal/**} request to carry a matching {@link SecurityHeaders#INTERNAL_KEY} header,
 * failing closed (401) otherwise. The matching header is attached automatically on outgoing
 * inter-service calls by {@link InternalKeyInterceptor}.
 *
 * <p>With no secret configured (the default, including all tests and local dev) the filter is inert
 * and logs a one-time warning — the control ships off and is switched on by setting the secret
 * consistently across every service, so adopting it needs no code change per service.
 */
public class InternalAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InternalAuthFilter.class);
    private static final String INTERNAL_PREFIX = "/internal/";

    private final byte[] secret;
    private final boolean enabled;
    private final ObjectMapper objectMapper;

    public InternalAuthFilter(String secret, ObjectMapper objectMapper) {
        this.enabled = secret != null && !secret.isBlank();
        this.secret = enabled ? secret.getBytes(StandardCharsets.UTF_8) : new byte[0];
        this.objectMapper = objectMapper;
        if (!enabled) {
            log.warn("aulara.internal.shared-secret is not set — /internal/** endpoints are unauthenticated "
                    + "(network-topology protection only). Set AULARA_INTERNAL_SHARED_SECRET on every service "
                    + "to require a shared key.");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Nothing to enforce when disabled, or off the internal surface — stay out of the hot path.
        String path = request.getRequestURI();
        return !enabled || path == null || !path.startsWith(INTERNAL_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(SecurityHeaders.INTERNAL_KEY);
        if (presented == null || !constantTimeEquals(presented)) {
            String path = request.getRequestURI();
            log.warn("rejected unauthenticated internal request to {} (missing/invalid {})",
                    path, SecurityHeaders.INTERNAL_KEY);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), ApiError.of(
                    HttpServletResponse.SC_UNAUTHORIZED, "Internal endpoint requires a valid service key", path));
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean constantTimeEquals(String presented) {
        return MessageDigest.isEqual(secret, presented.getBytes(StandardCharsets.UTF_8));
    }
}
