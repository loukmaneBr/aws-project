package com.aulara.user.security;

import com.aulara.user.config.JwtProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Writes revocation keys to Redis; the api-gateway reads the same keys (same prefixes) to reject
 * tokens: a per-token entry on logout, and a per-user block on deactivation (Step 17) so a
 * deactivated account is locked out immediately, not after its token's natural expiry.
 */
@Component
public class TokenBlacklistWriter {

    /** Must match api-gateway's {@code TokenBlacklist.KEY_PREFIX}. */
    public static final String KEY_PREFIX = "aulara:jwt:blacklist:";
    /** Must match api-gateway's {@code TokenBlacklist.USER_BLOCK_PREFIX}. */
    public static final String USER_BLOCK_PREFIX = "aulara:user:deactivated:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public TokenBlacklistWriter(StringRedisTemplate redis, JwtProperties properties) {
        this.redis = redis;
        // TTL = max token life: after it, any token issued before the write has expired anyway.
        this.ttl = Duration.ofHours(properties.expiryHours());
    }

    public void revoke(String jti) {
        redis.opsForValue().set(KEY_PREFIX + jti, "revoked", ttl);
    }

    public void blockUser(Long userId) {
        redis.opsForValue().set(USER_BLOCK_PREFIX + userId, "deactivated", ttl);
    }

    /** Clears the per-user block on reactivation, so the account may log in again immediately. */
    public void unblockUser(Long userId) {
        redis.delete(USER_BLOCK_PREFIX + userId);
    }
}
