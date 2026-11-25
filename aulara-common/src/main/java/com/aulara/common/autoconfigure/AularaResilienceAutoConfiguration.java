package com.aulara.common.autoconfigure;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Duration;

/**
 * Centralised Resilience4j defaults for every service's inter-service {@code CircuitBreakerFactory} (H4,
 * {@code docs/BACKEND_REVIEW.md}).
 *
 * <p>Spring Cloud's out-of-the-box default applies a <b>1 s</b> {@code TimeLimiter}. Because the blocking
 * breaker runs the call on a worker thread under that limit, it cancels a <em>slow</em> (not down)
 * downstream after 1 s — well before the clients' 3 s HTTP read-timeout can apply — turning ordinary
 * latency into 503s on attendance/session gating. Here the TimeLimiter is set comfortably above the
 * client connect+read timeouts (so the HTTP read-timeout is the real deadline and the TimeLimiter is only
 * a backstop), and the breaker thresholds (window / minimum calls / failure rate / open duration) are set
 * intentionally rather than inherited by accident.
 *
 * <p>4xx client responses are NOT counted as failures: a {@code 404}/{@code 400}/{@code 403} from a
 * downstream is a request/business outcome (e.g. "no plan", "not found"), not that downstream being
 * unavailable, so it must not open the breaker. Only 5xx, timeouts and connection errors do.
 *
 * <p>Conditional on resilience4j being on the classpath, so org-/user-service (which declare no breakers)
 * are unaffected. All thresholds are overridable via {@code aulara.resilience.*}.
 */
@AutoConfiguration
@ConditionalOnClass(Resilience4JCircuitBreakerFactory.class)
public class AularaResilienceAutoConfiguration {

    @Bean
    public Customizer<Resilience4JCircuitBreakerFactory> aularaCircuitBreakerDefaults(
            @Value("${aulara.resilience.time-limiter-ms:6000}") long timeLimiterMs,
            @Value("${aulara.resilience.sliding-window-size:20}") int slidingWindowSize,
            @Value("${aulara.resilience.minimum-calls:10}") int minimumCalls,
            @Value("${aulara.resilience.failure-rate-threshold:50}") float failureRateThreshold,
            @Value("${aulara.resilience.wait-in-open-ms:10000}") long waitInOpenMs) {

        TimeLimiterConfig timeLimiter = TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(timeLimiterMs))
                .cancelRunningFuture(true)
                .build();

        CircuitBreakerConfig breaker = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(slidingWindowSize)
                .minimumNumberOfCalls(minimumCalls)
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(Duration.ofMillis(waitInOpenMs))
                .permittedNumberOfCallsInHalfOpenState(5)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                // A downstream's own 4xx is a business/request outcome, not an availability failure.
                .ignoreExceptions(HttpClientErrorException.class)
                .build();

        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .timeLimiterConfig(timeLimiter)
                .circuitBreakerConfig(breaker)
                .build());
    }
}
