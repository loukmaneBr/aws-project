package com.aulara.user.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * SEC-001 per-account failed-login backoff. A Redis counter keyed by {@code org:email} (independent of
 * client IP) temporarily locks an account after too many failures within a window, so a distributed
 * credential-stuffing run cannot guess at full speed even from many source addresses.
 *
 * <p>Two deliberate properties: it <b>fails open</b> on a Redis outage (an abuse control must not lock
 * every user out when the cache is down) with an alarm log; and it counts <b>every</b> failed attempt,
 * including unknown emails, so the lock never becomes an account-existence oracle — the same 429 is
 * returned for any over-threshold key. The window auto-expires, bounding any lock-out-DoS to it.
 */
@Component
public class LoginAttemptLimiter {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptLimiter.class);
    private static final String KEY_PREFIX = "aulara:login:fail:";

    private final StringRedisTemplate redis;
    private final int maxAttempts;
    private final Duration window;

    public LoginAttemptLimiter(StringRedisTemplate redis,
                               @Value("${aulara.auth.login-lockout.max-attempts:10}") int maxAttempts,
                               @Value("${aulara.auth.login-lockout.window-seconds:900}") long windowSeconds) {
        this.redis = redis;
        this.maxAttempts = maxAttempts;
        this.window = Duration.ofSeconds(windowSeconds);
    }

    private String key(long orgId, String email) {
        return KEY_PREFIX + orgId + ":" + (email == null ? "" : email.trim().toLowerCase());
    }

    /** @return true if this account has too many recent failures and must be refused now. */
    public boolean isLocked(long orgId, String email) {
        try {
            String value = redis.opsForValue().get(key(orgId, email));
            return value != null && Integer.parseInt(value) >= maxAttempts;
        } catch (RuntimeException ex) {
            log.warn("login-lockout check skipped (Redis unavailable): {}", ex.toString());
            return false; // fail open
        }
    }

    /** Records a failed attempt, starting the expiry window on the first failure. */
    public void recordFailure(long orgId, String email) {
        try {
            String key = key(orgId, email);
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, window);
            }
        } catch (RuntimeException ex) {
            log.warn("login-lockout increment skipped (Redis unavailable): {}", ex.toString());
        }
    }

    /** Clears the counter after a successful login. */
    public void reset(long orgId, String email) {
        try {
            redis.delete(key(orgId, email));
        } catch (RuntimeException ex) {
            log.warn("login-lockout reset skipped (Redis unavailable): {}", ex.toString());
        }
    }
}
