package com.aulara.gateway.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M3 — the Redis-outage fail mode of the revocation checks. A real Redis-up path is covered by
 * {@code GatewayRevocationIntegrationTest}; here Redis always throws so we pin the behaviour when it
 * is unreachable: fail-closed (default) treats the request as revoked, fail-open does not, and each
 * outage increments its alerting counter.
 */
class TokenBlacklistTest {

    /** A StringRedisTemplate whose key lookups behave as if Redis is unreachable. */
    private static StringRedisTemplate unreachableRedis() {
        return new StringRedisTemplate() {
            @Override
            public Boolean hasKey(String key) {
                throw new org.springframework.dao.QueryTimeoutException("redis unreachable");
            }
        };
    }

    @Test
    void failClosedTreatsUnreachableRedisAsRevoked() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        TokenBlacklist blacklist = new TokenBlacklist(unreachableRedis(), meters, true);

        assertThat(blacklist.isBlacklisted("jti-1")).isTrue();
        assertThat(blacklist.isUserBlocked("42")).isTrue();
        assertThat(meters.get("aulara.failclosed").tag("component", "revocation").counter().count())
                .isEqualTo(2.0);
    }

    @Test
    void failOpenSkipsRevocationWhenRedisUnreachable() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        TokenBlacklist blacklist = new TokenBlacklist(unreachableRedis(), meters, false);

        assertThat(blacklist.isBlacklisted("jti-1")).isFalse();
        assertThat(blacklist.isUserBlocked("42")).isFalse();
        assertThat(meters.get("aulara.failopen").tag("component", "revocation").counter().count())
                .isEqualTo(2.0);
    }

    @Test
    void blankInputsAreNeverTreatedAsRevokedEvenFailClosed() {
        TokenBlacklist blacklist = new TokenBlacklist(unreachableRedis(), new SimpleMeterRegistry(), true);
        // No Redis lookup happens for blank ids, so the fail mode never comes into play.
        assertThat(blacklist.isBlacklisted(null)).isFalse();
        assertThat(blacklist.isBlacklisted("")).isFalse();
        assertThat(blacklist.isUserBlocked(" ")).isFalse();
    }
}
