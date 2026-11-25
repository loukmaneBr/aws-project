package com.aulara.gateway.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * Per-IP fixed-window rate limit on the open (unauthenticated) write surfaces, to blunt brute-force
 * and credential-stuffing. Redis-backed and <b>fail-open</b>: if Redis is unreachable the request is
 * allowed (a cache outage must not lock everyone out), with an alarm log. Per-account lockout backoff
 * (which needs the request body) is handled in user-service and is out of scope here.
 *
 * <p>Instantiated once per surface with its own key prefix and budget (Phase 14): login is guessable
 * and gets a tight budget, while refresh presents a 256-bit secret that cannot be brute-forced and
 * gets a larger one — a whole office behind a single NAT address refreshes legitimately every hour,
 * and must not be throttled as if it were an attacker.
 */
public class LoginRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(LoginRateLimiter.class);

    private final StringRedisTemplate redis;
    private final String keyPrefix;
    private final int maxAttempts;
    private final Duration window;
    private final Counter failOpen;

    public LoginRateLimiter(StringRedisTemplate redis, String keyPrefix, int maxAttempts, Duration window,
                            MeterRegistry meters) {
        this.redis = redis;
        this.keyPrefix = keyPrefix;
        this.maxAttempts = maxAttempts;
        this.window = window;
        // Alerting signal (A5): a prolonged Redis outage disables this rate limit (fail-open). Counted per surface
        // as aulara.failopen{component=rate-limit,surface=<prefix>} so it can be alerted on, not just logged.
        this.failOpen = Counter.builder("aulara.failopen")
                .tag("component", "rate-limit").tag("surface", keyPrefix)
                .description("Rate-limit checks skipped because Redis was unreachable (fail-open)")
                .register(meters);
    }

    /** @return true if this client IP may attempt a login now; false if it has exceeded the window. */
    public boolean allow(String clientIp) {
        if (clientIp == null || clientIp.isBlank()) {
            return true;
        }
        String key = keyPrefix + clientIp;
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, window);
            }
            return count == null || count <= maxAttempts;
        } catch (RuntimeException ex) {
            failOpen.increment();
            log.warn("fail-open component=rate-limit surface={}: rate-limit check skipped (Redis unavailable): {}",
                    keyPrefix, ex.toString());
            return true; // fail open
        }
    }
}
