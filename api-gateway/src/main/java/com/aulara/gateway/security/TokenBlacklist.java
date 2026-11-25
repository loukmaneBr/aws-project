package com.aulara.gateway.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Revocation checks against Redis. user-service writes both key families: a per-token entry
 * ({@code jti}) on logout, and a per-user block on deactivation — so a deactivated user is locked
 * out immediately instead of riding out their token's remaining life (Step 17).
 *
 * <p>M3: the behaviour when Redis is <b>unreachable</b> is configurable via
 * {@code aulara.auth.revocation.fail-closed} (default {@code true}):
 * <ul>
 *   <li><b>fail-closed</b> (default): a check that cannot reach Redis treats the request as revoked
 *       (returns {@code true}) → the gateway rejects it (401). Revoked/deactivated tokens can never
 *       ride out a cache outage, at the cost of rejecting <em>all</em> authenticated traffic while
 *       Redis is down — so pair this with Redis HA and alerting on the metric below.</li>
 *   <li><b>fail-open</b>: a check that cannot reach Redis returns {@code false} (revocation not
 *       enforced), so a cache blip degrades availability-first rather than rejecting everyone. The
 *       1h access-token TTL bounds the exposure window.</li>
 * </ul>
 * Either way the outage is counted (A5 alerting): {@code aulara.failclosed}/{@code aulara.failopen}
 * tagged {@code component=revocation}.
 */
public class TokenBlacklist {

    public static final String KEY_PREFIX = "aulara:jwt:blacklist:";
    public static final String USER_BLOCK_PREFIX = "aulara:user:deactivated:";

    private static final Logger log = LoggerFactory.getLogger(TokenBlacklist.class);

    private final StringRedisTemplate redis;
    private final boolean failClosed;
    private final Counter failOpen;
    private final Counter failClosedCounter;

    public TokenBlacklist(StringRedisTemplate redis, MeterRegistry meters, boolean failClosed) {
        this.redis = redis;
        this.failClosed = failClosed;
        // Alerting signals (A5): count Redis-outage events during revocation so a prolonged outage — during
        // which revocation is either skipped (open) or blocking all auth (closed) — is visible as a metric.
        this.failOpen = Counter.builder("aulara.failopen")
                .tag("component", "revocation")
                .description("Revocation checks skipped because Redis was unreachable (fail-open)")
                .register(meters);
        this.failClosedCounter = Counter.builder("aulara.failclosed")
                .tag("component", "revocation")
                .description("Requests rejected because a revocation check could not reach Redis (fail-closed)")
                .register(meters);
    }

    /**
     * @return true if the token id is revoked. When Redis is unreachable, the result follows the
     * configured fail mode (fail-closed by default → treated as revoked).
     */
    public boolean isBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return hasKey(KEY_PREFIX + jti);
    }

    /**
     * @return true if every token of this user is revoked (account deactivated). When Redis is
     * unreachable, the result follows the configured fail mode (fail-closed by default).
     */
    public boolean isUserBlocked(String userId) {
        if (userId == null || userId.isBlank()) {
            return false;
        }
        return hasKey(USER_BLOCK_PREFIX + userId);
    }

    private boolean hasKey(String key) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(key));
        } catch (RuntimeException ex) {
            if (failClosed) {
                failClosedCounter.increment();
                log.warn("fail-closed component=revocation: rejecting request, revocation check "
                        + "could not reach Redis: {}", ex.toString());
                return true;
            }
            failOpen.increment();
            log.warn("fail-open component=revocation: revocation check skipped (Redis unavailable): {}", ex.toString());
            return false;
        }
    }
}
