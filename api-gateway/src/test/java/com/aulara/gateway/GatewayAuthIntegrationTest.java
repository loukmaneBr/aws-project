package com.aulara.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the real gateway on a random port and exercises the JWT auth boundary end-to-end.
 * Eureka is disabled, so {@code lb://} routes have no instances: a request that PASSES the auth
 * filter is routed and fails downstream (5xx) — the assertions therefore check "is / is not 401",
 * which isolates the filter's decision from the (not-yet-existing) downstream services.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "eureka.client.enabled=false")
class GatewayAuthIntegrationTest {

    // Matches the dev default in application.yml (JWT_SECRET is unset under test).
    private static final String SECRET = "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.create("http://localhost:" + environment.getProperty("local.server.port"));
    }

    private HttpStatusCode get(String path, String bearer) {
        RestClient.RequestHeadersSpec<?> spec = rest().get().uri(path);
        if (bearer != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        return spec.exchange((request, response) -> response.getStatusCode());
    }

    private HttpStatusCode post(String path) {
        return rest().post().uri(path).exchange((request, response) -> response.getStatusCode());
    }

    private String token(String userId, String role, long ttlMillis) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder()
                .subject(userId)
                .id("jti-" + now)
                .claim("role", role)
                .issuedAt(new Date(now))
                .expiration(new Date(now + ttlMillis));
        // Real tenant tokens always carry an org claim (the issuer stamps it); platform tokens are org-less
        // by design. Stamp org for tenant roles so the now-mandatory org gate (M1,
        // aulara.auth.accept-legacy-tokens=false) is exercised against realistic tokens.
        if (!"PLATFORM_ADMIN".equals(role)) {
            builder.claim("org", "1");
        }
        return builder.signWith(key).compact();
    }

    @Test
    void protectedPathWithoutTokenIs401() {
        assertThat(get("/api/courses/1", null)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void invalidTokenIs401() {
        assertThat(get("/api/courses/1", "garbage-not-a-jwt")).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void expiredTokenIs401() {
        assertThat(get("/api/courses/1", token("1", "ADMIN", -1_000))).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void validTokenPassesTheFilter() {
        // Passes auth; routing to lb://course-service has no instance -> not 401.
        assertThat(get("/api/courses/1", token("1", "ADMIN", 60_000))).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void openLoginPathIsNotBlocked() {
        // login is public: reaches routing (no instance -> not 401).
        assertThat(post("/api/users/login")).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void openRefreshPathIsNotBlocked() {
        // Refresh must be open (Phase 14): a client calls it precisely when its access token has
        // expired, and it authenticates with the refresh token in the body rather than a bearer.
        assertThat(post("/api/users/refresh")).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void publicSchoolDirectoryReadsAreOpen() {
        // V11: the public directory + profile are readable without a token (reach routing, no instance
        // here -> not 401). This is the surface the Flutter app's public entry screen calls.
        assertThat(get("/api/public/schools", null)).isNotEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/public/schools/some-slug", null)).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void aWriteToThePublicPrefixIsStillTokenGated() {
        // Only GET is opened under /api/public/**. A POST there is not a public surface and must still
        // hit the token gate — so an unauthenticated write dies at the gateway with 401.
        assertThat(post("/api/public/schools")).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ----------------------------------------------------------------- CORS (Phase 14)

    /** A browser preflight: OPTIONS carrying Origin + the intended method, and never a bearer token. */
    private org.springframework.http.ResponseEntity<Void> preflight(String path, String origin) {
        return rest().method(org.springframework.http.HttpMethod.OPTIONS).uri(path)
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
                .exchange((request, response) -> org.springframework.http.ResponseEntity
                        .status(response.getStatusCode()).headers(response.getHeaders()).build());
    }

    @Test
    void preflightFromAnAllowedOriginIsAnsweredWithoutAuthentication() {
        var response = preflight("/api/courses/1", "http://localhost:3000");

        // Answered by the CORS filter ahead of the auth filter — an unauthenticated OPTIONS must not
        // become a 401, which a browser would report as an opaque CORS failure.
        assertThat(response.getStatusCode()).isNotEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:3000");
        // The filter echoes the headers the browser asked for (matched case-insensitively against the
        // allow-list), so compare without regard to case.
        assertThat(response.getHeaders().getAccessControlAllowHeaders())
                .map(String::toLowerCase).contains("authorization", "content-type");
    }

    @Test
    void preflightFromAnUnknownOriginIsRefused() {
        var response = preflight("/api/courses/1", "https://evil.example.com");
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void registerIsNoLongerOpen() {
        // No public registration (plan v2): an unauthenticated register attempt dies at the gateway.
        assertThat(post("/api/users/register")).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void gatewayActuatorIsNotGatedByAuth() {
        // Not under /api/**, so the auth filter leaves it alone. Status may be 200 or 503
        // (the Redis health indicator is DOWN when Redis isn't running) but never 401.
        assertThat(get("/actuator/health", null)).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ------------------------------------------------------ platform / tenant separation (Phase 04)

    @Test
    @Tag("tenant-isolation")
    void platformTokenIsRejectedOnTenantRoute() {
        assertThat(get("/api/courses/1", token("1", "PLATFORM_ADMIN", 60_000)))
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @Tag("tenant-isolation")
    void tenantTokenIsRejectedOnPlatformRoute() {
        assertThat(get("/api/platform/organizations/1", token("1", "ADMIN", 60_000)))
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void platformTokenReachesPlatformRoute() {
        // Passes auth + platform guard; routing to lb://organization-service has no instance here,
        // so it is neither 401 nor 403.
        HttpStatusCode status = get("/api/platform/organizations/1", token("1", "PLATFORM_ADMIN", 60_000));
        assertThat(status).isNotEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status).isNotEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void platformLoginPathIsOpen() {
        // Minting a platform token cannot itself require one: /api/platform/login is unauthenticated
        // (reaches routing, no instance -> not 401, and not 403 from the platform guard).
        HttpStatusCode status = post("/api/platform/login");
        assertThat(status).isNotEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status).isNotEqualTo(HttpStatus.FORBIDDEN);
    }
}
