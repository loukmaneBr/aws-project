package com.aulara.common.security;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;

/**
 * SEC-006 startup guard for the shared HS256 signing secret. Registered (by
 * {@code AularaCommonAutoConfiguration}) only where a secret is configured — the issuers (user-service,
 * organization-service) and the validator (api-gateway). The signing scheme is unchanged (symmetric
 * HS256); this only refuses to start with an unsafe secret:
 * <ul>
 *   <li>always: the secret must be at least 32 bytes (HS256 needs a 256-bit key);</li>
 *   <li>unless a {@code dev}/{@code test} profile is explicitly active: the secret must not be the committed
 *       dev default — that value is public, so booting with it would let anyone forge a token for any
 *       user/org/role. M4: this is <b>fail-closed</b> (see {@link SafetyProfiles}) — a deployment that
 *       forgets {@code SPRING_PROFILES_ACTIVE=prod} (empty/{@code staging}/unknown profile) is still
 *       refused, rather than silently booting with the public signing key.</li>
 * </ul>
 * The secret value is never logged — only its byte length, or the fact that it equals the known default.
 */
public class JwtSecretValidator {

    /** The committed dev-only fallback; must never sign or verify tokens under a prod profile. */
    static final String DEV_DEFAULT = "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef";
    private static final int MIN_BYTES = 32;

    private final String secret;
    private final Environment environment;

    public JwtSecretValidator(String secret, Environment environment) {
        this.secret = secret;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        int length = secret == null ? 0 : secret.getBytes(StandardCharsets.UTF_8).length;
        if (length < MIN_BYTES) {
            throw new IllegalStateException(
                    "aulara.security.jwt.secret must be at least " + MIN_BYTES + " bytes for HS256 (was " + length + ")");
        }
        if (!SafetyProfiles.isRelaxed(environment) && DEV_DEFAULT.equals(secret)) {
            throw new IllegalStateException("Refusing to start with the committed dev JWT secret outside an "
                    + "explicit dev/test profile; the dev key is public. Set a strong, unique JWT_SECRET from "
                    + "your secrets store (and SPRING_PROFILES_ACTIVE=prod in deployed environments).");
        }
    }
}
