package com.aulara.notification.client;

import com.aulara.common.exception.ServiceUnavailableException;
import com.aulara.common.security.Role;
import com.aulara.common.security.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Resolves role audiences via user-service behind a circuit breaker. Consumers use
 * {@link #adminIdsOrEmpty()} — a resolution failure must never block persisting the primary
 * recipients' notifications. Broadcast uses {@link #idsOf(Role)} and fails loudly instead.
 */
@Component
public class AudienceResolver {

    private static final Logger log = LoggerFactory.getLogger(AudienceResolver.class);

    private final UserClient users;
    private final CircuitBreaker breaker;

    public AudienceResolver(UserClient users, CircuitBreakerFactory<?, ?> factory) {
        this.users = users;
        this.breaker = factory.create("user-service");
    }

    /** Strict resolution (broadcast path): 503 when user-service is unreachable. */
    public List<Long> idsOf(Role role) {
        // The breaker runs the call on a worker thread: carry the event's tenant across, or a role audience (e.g. the
        // admins to notify) is resolved in org #1.
        return breaker.run(TenantContext.propagating(() -> users.idsByRole(role)), throwable -> {
            log.warn("audience resolution failed for role {}: {}", role, throwable.toString());
            throw new ServiceUnavailableException("user-service is unavailable; cannot resolve audience " + role);
        });
    }

    /** Lenient resolution (event-consumer path): empty on failure, primary recipients still served. */
    public List<Long> adminIdsOrEmpty() {
        // "The admins" are the OWNER and the ORG_ADMINs (Role#isAdminLevel). Resolving ORG_ADMIN alone left a centre whose
        // only admin is its owner — the normal first setup — with nobody to notify. Each role is resolved leniently on its
        // own, so one failing lookup never hides the other's recipients.
        java.util.LinkedHashSet<Long> admins = new java.util.LinkedHashSet<>();
        for (Role role : new Role[]{Role.OWNER, Role.ORG_ADMIN}) {
            try {
                admins.addAll(idsOf(role));
            } catch (RuntimeException ex) {
                // lenient: an unreachable user-service must not block the primary recipients
            }
        }
        return List.copyOf(admins);
    }
}
