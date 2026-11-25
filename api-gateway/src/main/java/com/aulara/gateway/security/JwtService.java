package com.aulara.gateway.security;

import com.aulara.gateway.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.Locator;
import io.jsonwebtoken.ProtectedHeader;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.HashMap;
import java.util.Map;

/**
 * Validates the HS256 Bearer token and exposes its claims. The gateway is the single point of JWT
 * validation; downstream services trust the headers it derives from these claims.
 *
 * <p><b>Key rotation (Phase 29, PR-C) is dual-accept.</b> The verifying key is chosen by the token's
 * {@code kid} header from a small keyset: the active key ({@code secret}/{@code activeKid}) and, only
 * during a rotation window, the retiring key ({@code previousSecret}/{@code previousKid}). A token
 * signed by either is accepted, so rotation is: add the new key here, flip the issuers to sign with it,
 * then drop the old key once every token it signed has expired — no flag day, no forced re-login.
 *
 * <p>A token whose {@code kid} is unknown is rejected. A token with <em>no</em> {@code kid} (issued
 * before this change; access tokens live ≤1h) falls back to the active key for backward compatibility.
 */
public class JwtService {

    private final Map<String, SecretKey> keysByKid = new HashMap<>();
    private final SecretKey activeKey;
    private final JwtParser parser;

    public JwtService(JwtProperties properties) {
        this.activeKey = hmac(properties.secret());
        keysByKid.put(properties.activeKid(), activeKey);
        if (isPresent(properties.previousSecret()) && isPresent(properties.previousKid())) {
            keysByKid.put(properties.previousKid(), hmac(properties.previousSecret()));
        }
        Locator<Key> keyLocator = header -> {
            String kid = (header instanceof ProtectedHeader ph) ? ph.getKeyId() : null;
            if (kid == null) {
                return activeKey; // pre-kid token: verify with the active secret (still authentic)
            }
            SecretKey key = keysByKid.get(kid);
            if (key == null) {
                throw new UnsupportedJwtException("Unknown signing key id");
            }
            return key;
        };
        this.parser = Jwts.parser().keyLocator(keyLocator).build();
    }

    private static SecretKey hmac(String secret) {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isPresent(String s) {
        return s != null && !s.isBlank();
    }

    /**
     * @return the verified claims (subject = userId, {@code role} claim = role).
     * @throws io.jsonwebtoken.JwtException if the token is malformed, tampered, expired, or signed by a
     *                                      key the gateway does not (or no longer) accepts.
     */
    public Claims parse(String token) {
        return parser.parseSignedClaims(token).getPayload();
    }
}
