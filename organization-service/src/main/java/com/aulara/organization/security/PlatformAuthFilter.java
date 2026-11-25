package com.aulara.organization.security;

import com.aulara.common.error.ApiError;
import com.aulara.common.security.SecurityHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Guards the cross-tenant provisioning surface {@code /api/platform/**}: only a caller carrying the
 * {@code PLATFORM_ADMIN} role (trusted gateway header) may proceed; tenant tokens (ADMIN, TEACHER,
 * …) and anonymous callers get 403. This is the same trusted-header model the domain services use;
 * the gateway will inject and client-strip the role on platform routes from Phase 04.
 */
@Component
public class PlatformAuthFilter extends OncePerRequestFilter {

    private static final String PLATFORM_PREFIX = "/api/platform/";
    /** Open: minting a platform token cannot itself require one. */
    private static final String LOGIN_PATH = "/api/platform/login";

    private final ObjectMapper objectMapper;
    private final byte[] gatewaySecret; // H6b: empty => gateway-key check disabled

    public PlatformAuthFilter(ObjectMapper objectMapper,
                              @org.springframework.beans.factory.annotation.Value("${aulara.gateway.shared-secret:}")
                              String gatewaySecret) {
        this.objectMapper = objectMapper;
        this.gatewaySecret = (gatewaySecret == null || gatewaySecret.isBlank())
                ? new byte[0] : gatewaySecret.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path == null || !path.startsWith(PLATFORM_PREFIX) || LOGIN_PATH.equals(path)) {
            chain.doFilter(request, response);
            return;
        }
        // H6b: this filter reads the raw X-User-Role header, so (when configured) it must independently
        // verify the gateway key — an in-network caller forging PLATFORM_ADMIN without going through the
        // gateway has no valid key and is rejected, not merely relying on IdentityFilter's trust gate.
        if (!gatewayKeyValid(request)) {
            forbidden(response, path, "Platform administrator access required");
            return;
        }
        String role = request.getHeader(SecurityHeaders.USER_ROLE);
        if (!PlatformRole.PLATFORM_ADMIN.equals(role)) {
            forbidden(response, path, "Platform administrator access required");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean gatewayKeyValid(HttpServletRequest request) {
        if (gatewaySecret.length == 0) {
            return true; // check disabled
        }
        String presented = request.getHeader(SecurityHeaders.GATEWAY_KEY);
        return presented != null && java.security.MessageDigest.isEqual(
                gatewaySecret, presented.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void forbidden(HttpServletResponse response, String path, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(),
                ApiError.of(HttpServletResponse.SC_FORBIDDEN, message, path));
    }
}
