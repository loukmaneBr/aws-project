package com.aulara.gateway.config;

import com.aulara.gateway.security.JwtService;
import com.aulara.gateway.security.LoginRateLimiter;
import com.aulara.gateway.security.TokenBlacklist;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class GatewayConfig {

    @Bean
    public JwtService jwtService(JwtProperties properties) {
        return new JwtService(properties);
    }

    @Bean
    public TokenBlacklist tokenBlacklist(StringRedisTemplate redisTemplate, MeterRegistry meters,
            @Value("${aulara.auth.revocation.fail-closed:true}") boolean failClosed) {
        return new TokenBlacklist(redisTemplate, meters, failClosed);
    }

    @Bean
    public LoginRateLimiter loginRateLimiter(
            StringRedisTemplate redisTemplate, MeterRegistry meters,
            @Value("${aulara.auth.login-rate-limit.max-attempts:10}") int maxAttempts,
            @Value("${aulara.auth.login-rate-limit.window-seconds:60}") long windowSeconds) {
        return new LoginRateLimiter(redisTemplate, "aulara:login:rl:", maxAttempts,
                Duration.ofSeconds(windowSeconds), meters);
    }

    /**
     * Refresh gets its own, larger budget (Phase 14). A password is guessable, so login is kept tight;
     * a refresh token is 256 random bits and cannot be brute-forced, while a whole tutoring centre
     * behind one NAT address legitimately refreshes every hour — throttling that as if it were an
     * attack would sign staff out of their own office.
     */
    @Bean
    public LoginRateLimiter refreshRateLimiter(
            StringRedisTemplate redisTemplate, MeterRegistry meters,
            @Value("${aulara.auth.refresh-rate-limit.max-attempts:60}") int maxAttempts,
            @Value("${aulara.auth.refresh-rate-limit.window-seconds:60}") long windowSeconds) {
        return new LoginRateLimiter(redisTemplate, "aulara:refresh:rl:", maxAttempts,
                Duration.ofSeconds(windowSeconds), meters);
    }

    /**
     * The public write surfaces added in Phase 25 (signup, verify, resend, forgot/reset password)
     * share a tight per-IP budget: these are once-in-a-while actions for a legitimate user, so a low
     * ceiling blunts scripted signup floods and password-reset spraying. The never-activated purge is
     * the second line for whatever a distributed attack slips past this.
     */
    @Bean
    public LoginRateLimiter signupRateLimiter(
            StringRedisTemplate redisTemplate, MeterRegistry meters,
            @Value("${aulara.auth.signup-rate-limit.max-attempts:10}") int maxAttempts,
            @Value("${aulara.auth.signup-rate-limit.window-seconds:3600}") long windowSeconds) {
        return new LoginRateLimiter(redisTemplate, "aulara:signup:rl:", maxAttempts,
                Duration.ofSeconds(windowSeconds), meters);
    }

    /**
     * Coarse per-user-per-org write ceiling (Phase 29): a generous abuse limit on authenticated
     * mutation requests that a busy front desk will never reach, but a scripted flood will. Redis-backed
     * and fail-open, like the others.
     */
    @Bean
    public LoginRateLimiter writeRateLimiter(
            StringRedisTemplate redisTemplate, MeterRegistry meters,
            @Value("${aulara.auth.write-rate-limit.max-attempts:300}") int maxAttempts,
            @Value("${aulara.auth.write-rate-limit.window-seconds:60}") long windowSeconds) {
        return new LoginRateLimiter(redisTemplate, "aulara:write:rl:", maxAttempts,
                Duration.ofSeconds(windowSeconds), meters);
    }
}
