package com.aulara.course.client;

import com.aulara.common.security.TenantContext;
import com.aulara.course.client.dto.EntitlementDto;
import com.aulara.course.domain.enums.EntitlementStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Circuit-broken facade over {@link SubscriptionClient} for the roster's entitlement badges (Phase C, D3).
 *
 * <p><b>Fail-open</b> (design decision D2/D3): entitlement is enrichment, never a gate. If
 * subscription-service is unreachable — outage, open breaker, or no registered instance — this returns an
 * empty map and each student's badge reads {@link EntitlementStatus#UNKNOWN}. A billing-side outage must
 * never break the roster the staff rely on for attendance.
 */
@Component
public class SubscriptionGateway {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionGateway.class);

    private final SubscriptionClient client;
    private final CircuitBreaker circuitBreaker;
    private final Counter failOpen;

    public SubscriptionGateway(SubscriptionClient client, CircuitBreakerFactory<?, ?> circuitBreakerFactory,
                               MeterRegistry meters) {
        this.client = client;
        this.circuitBreaker = circuitBreakerFactory.create("subscription-service");
        // Alerting signal (A5): entitlement is enrichment and fails open to UNKNOWN when subscription-service is
        // down; counted as aulara.failopen{component=entitlement} so a prolonged outage is visible as a metric.
        this.failOpen = Counter.builder("aulara.failopen")
                .tag("component", "entitlement")
                .description("Entitlement lookups that fell open to UNKNOWN because subscription-service was unreachable")
                .register(meters);
    }

    /** Entitlement status per student for one course; students the snapshot omits are left to the caller. */
    public Map<Long, EntitlementStatus> entitlements(Long courseId, List<Long> studentIds) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        try {
            // The breaker runs the call on a worker thread: carry the caller's tenant across, or the callee reads org #1.
            List<EntitlementDto> snapshot = circuitBreaker.run(TenantContext.propagating(() -> client.entitlements(courseId, studentIds)));
            return snapshot.stream().collect(Collectors.toMap(
                    EntitlementDto::studentId, e -> EntitlementStatus.from(e.status()), (a, b) -> a));
        } catch (RuntimeException ex) {
            failOpen.increment();
            log.warn("fail-open component=entitlement: subscription-service entitlements unavailable for course {}: {} — badges read UNKNOWN",
                    courseId, ex.toString());
            return Map.of();
        }
    }
}
