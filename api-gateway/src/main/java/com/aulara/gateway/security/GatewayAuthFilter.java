package com.aulara.gateway.security;

import com.aulara.common.error.ApiError;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * The gateway's authentication boundary (blueprint §5.3). Runs before routing:
 * <ul>
 *   <li>non-{@code /api/**} paths (e.g. the gateway's own actuator) pass through;</li>
 *   <li>the open login endpoint passes through with identity headers stripped, behind a per-IP
 *       rate limit;</li>
 *   <li>every other {@code /api/**} request requires a valid, non-revoked Bearer JWT, else 401;</li>
 *   <li>the {@code org} claim is injected as {@code X-Org-Id} (client value always stripped);</li>
 *   <li>platform and tenant surfaces are kept apart: {@code /api/platform/**} requires the
 *       {@code PLATFORM_ADMIN} role, and a platform token is refused on tenant routes.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
public class GatewayAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";
    private static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";
    private static final String PLATFORM_PREFIX = "/api/platform/";
    /** Unauthenticated public read surface (the school directory) — GETs here need no token. */
    private static final String PUBLIC_READ_PREFIX = "/api/public/";

    private static final String REFRESH_PATH = "/api/users/refresh";

    // Phase 25 open, throttled public write surfaces (signup funnel + password recovery).
    private static final java.util.Set<String> SIGNUP_SURFACES = java.util.Set.of(
            "/api/signup", "/api/signup/verify", "/api/signup/resend",
            "/api/users/forgot-password", "/api/users/reset-password");

    private final JwtService jwtService;
    private final TokenBlacklist blacklist;
    private final LoginRateLimiter loginRateLimiter;
    private final LoginRateLimiter refreshRateLimiter;
    private final LoginRateLimiter signupRateLimiter;
    private final LoginRateLimiter writeRateLimiter;
    private final ObjectMapper objectMapper;

    /**
     * M1: the org claim is now <b>mandatory</b> for tenant tokens (default {@code false}). Tokens issued
     * before the org claim existed (Phase 03 and earlier) are long expired under the 1h TTL and the issuer
     * has always stamped {@code org} since, so a tenant token without one is treated as a forgery/bug and
     * rejected rather than silently resolving downstream to the default organization (the fail-open-to-org-1
     * gap). Set {@code aulara.auth.accept-legacy-tokens=true} only to temporarily reopen that window.
     */
    private final boolean acceptLegacyTokens;

    /**
     * SEC-001: how many trusted reverse proxies sit between the client and the gateway. The client IP is
     * taken as the Nth-from-the-right {@code X-Forwarded-For} hop (the one our outermost proxy appended);
     * {@code 0} (the default) trusts <b>no</b> XFF and uses the direct socket address, so a forged XFF
     * cannot mint a fresh rate-limit bucket. Set it to the real proxy count in a fronted deployment.
     */
    private final int trustedProxyCount;

    public GatewayAuthFilter(JwtService jwtService, TokenBlacklist blacklist,
                             @Qualifier("loginRateLimiter") LoginRateLimiter loginRateLimiter,
                             @Qualifier("refreshRateLimiter") LoginRateLimiter refreshRateLimiter,
                             @Qualifier("signupRateLimiter") LoginRateLimiter signupRateLimiter,
                             @Qualifier("writeRateLimiter") LoginRateLimiter writeRateLimiter,
                             ObjectMapper objectMapper,
                             @Value("${aulara.auth.accept-legacy-tokens:false}") boolean acceptLegacyTokens,
                             @Value("${aulara.auth.trusted-proxy-count:0}") int trustedProxyCount,
                             @Value("${aulara.gateway.shared-secret:}") String gatewaySecret) {
        this.jwtService = jwtService;
        this.blacklist = blacklist;
        this.loginRateLimiter = loginRateLimiter;
        this.refreshRateLimiter = refreshRateLimiter;
        this.signupRateLimiter = signupRateLimiter;
        this.writeRateLimiter = writeRateLimiter;
        this.objectMapper = objectMapper;
        this.acceptLegacyTokens = acceptLegacyTokens;
        this.trustedProxyCount = trustedProxyCount;
        // H6b: injected on proxied requests so downstream IdentityFilter trusts the identity headers.
        // Null when unconfigured (the wrapper then injects nothing and the check stays off).
        this.gatewaySecret = (gatewaySecret == null || gatewaySecret.isBlank()) ? null : gatewaySecret;
    }

    private final String gatewaySecret;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();

        // Only /api/** is proxied and guarded. Anything else (gateway actuator, etc.) is gateway-local.
        if (path == null || !path.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }

        // Public school directory (V11): the one unauthenticated READ surface. GET /api/public/** needs no
        // token, and every client-supplied identity header (incl. X-Org-Id) is stripped so nothing can be
        // forged into a downstream tenant scope. Reads only; a non-GET to /api/public/** falls through to
        // the token gate below (there is no such endpoint, so it 401s).
        if (isPublicRead(request)) {
            chain.doFilter(new IdentityHeadersRequestWrapper(request, null, null, null, null), response);
            return;
        }

        // The single open endpoint issues authentication, so it needs no token — but is rate-limited,
        // and any client-supplied identity headers (incl. X-Org-Id) are stripped so they cannot be
        // forged into downstream calls. There is no public registration (plan v2 §0.2).
        if (isOpen(request)) {
            if (!limiterFor(path).allow(clientIp(request))) {
                tooManyRequests(response, path);
                return;
            }
            chain.doFilter(new IdentityHeadersRequestWrapper(request, null, null, null, null), response);
            return;
        }

        String token = bearerToken(request);
        if (token == null) {
            unauthorized(response, path, "Missing or malformed Authorization header");
            return;
        }
        try {
            Claims claims = jwtService.parse(token);
            if (blacklist.isBlacklisted(claims.getId()) || blacklist.isUserBlocked(claims.getSubject())) {
                unauthorized(response, path, "Token has been revoked");
                return;
            }
            String userId = claims.getSubject();
            String role = claims.get("role", String.class);
            if (userId == null || role == null) {
                unauthorized(response, path, "Token is missing required claims");
                return;
            }

            boolean platformPath = path.startsWith(PLATFORM_PREFIX);
            boolean platformRole = PLATFORM_ADMIN.equals(role);
            if (platformPath && !platformRole) {
                forbidden(response, path, "Platform administrator access required");
                return;
            }
            if (!platformPath && platformRole) {
                forbidden(response, path, "Platform token cannot access tenant resources");
                return;
            }

            String orgId = claims.get("org", String.class);
            // Tenant tokens must carry an org claim once the rollout window closes. Platform tokens
            // are org-less by design (they operate outside any tenant).
            if (!platformRole && orgId == null && !acceptLegacyTokens) {
                unauthorized(response, path, "Token is missing the organization claim");
                return;
            }

            // Coarse abuse ceiling on writes (Phase 29): per user, per org, on mutation methods only.
            // Reads are never throttled here; the open surfaces above have their own per-IP limits.
            if (isMutation(request.getMethod())
                    && !writeRateLimiter.allow(userId + ":" + (orgId != null ? orgId : "platform"))) {
                rateLimited(response, path, "Too many write requests; please slow down");
                return;
            }

            String branches = claims.get("branches", String.class); // Phase E: caller's branch scope
            String capabilities = claims.get("capabilities", String.class); // Phase K: delegable capabilities
            chain.doFilter(
                    new IdentityHeadersRequestWrapper(request, userId, role, orgId, claims.getId(), branches,
                            capabilities, gatewaySecret),
                    response);
        } catch (JwtException | IllegalArgumentException ex) {
            unauthorized(response, path, "Invalid or expired token");
        }
    }

    /** GET on the public directory prefix: open, unauthenticated, identity-stripped. */
    private boolean isPublicRead(HttpServletRequest request) {
        return HttpMethod.GET.matches(request.getMethod())
                && request.getRequestURI().startsWith(PUBLIC_READ_PREFIX);
    }

    private boolean isOpen(HttpServletRequest request) {
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return false;
        }
        String uri = request.getRequestURI();
        // Login, platform-admin login, and refresh, plus the Phase 25 public funnel (signup + verify +
        // resend) and password recovery (forgot/reset). Every one is a write surface that issues or
        // resets credentials, so it is open by construction and throttled instead of token-gated.
        return "/api/users/login".equals(uri)
                || "/api/users/refresh".equals(uri)
                || "/api/platform/login".equals(uri)
                || SIGNUP_SURFACES.contains(uri);
    }

    private LoginRateLimiter limiterFor(String path) {
        if (REFRESH_PATH.equals(path)) {
            return refreshRateLimiter;
        }
        if (SIGNUP_SURFACES.contains(path)) {
            return signupRateLimiter;
        }
        return loginRateLimiter;
    }

    private String  bearerToken(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER) && header.length() > BEARER.length()) {
            return header.substring(BEARER.length()).trim();
        }
        return null;
    }

    private String clientIp(HttpServletRequest request) {
        return clientIpFrom(request.getHeader("X-Forwarded-For"), request.getRemoteAddr(), trustedProxyCount);
    }

    /**
     * SEC-001: X-Forwarded-For is fully client-controlled. Trust only the hop our own proxies appended —
     * with N trusted proxies the real client is the Nth entry from the right — and ignore XFF entirely when
     * no proxy is configured (default), so a rotating forged XFF cannot spawn fresh rate-limit buckets.
     * Package-private and pure so the derivation can be unit-tested without a servlet container.
     */
    static String clientIpFrom(String xff, String remoteAddr, int trustedProxyCount) {
        if (trustedProxyCount > 0 && xff != null && !xff.isBlank()) {
            String[] hops = xff.split(",");
            int idx = hops.length - trustedProxyCount;
            if (idx >= 0 && idx < hops.length && !hops[idx].trim().isBlank()) {
                return hops[idx].trim();
            }
        }
        return remoteAddr;
    }

    private void unauthorized(HttpServletResponse response, String path, String message) throws IOException {
        writeError(response, HttpServletResponse.SC_UNAUTHORIZED, message, path);
    }

    private void forbidden(HttpServletResponse response, String path, String message) throws IOException {
        writeError(response, HttpServletResponse.SC_FORBIDDEN, message, path);
    }

    private void tooManyRequests(HttpServletResponse response, String path) throws IOException {
        writeError(response, 429, "Too many login attempts; please try again later", path);
    }

    private static boolean isMutation(String method) {
        return HttpMethod.POST.matches(method) || HttpMethod.PUT.matches(method)
                || HttpMethod.PATCH.matches(method) || HttpMethod.DELETE.matches(method);
    }

    private void rateLimited(HttpServletResponse response, String path, String message) throws IOException {
        writeError(response, 429, message, path);
    }

    private void writeError(HttpServletResponse response, int status, String message, String path)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), ApiError.of(status, message, path));
    }
}
