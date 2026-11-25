package com.aulara.user.service;

import com.aulara.user.client.OrgEntitlementClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * A school's active-teacher allowance (BR-16), cached for a few minutes and refreshed from organization-service on a
 * miss. Fail-open: while the allowance is unknown (a school without a subscription, or organization-service
 * unreachable and nothing cached) no limit applies. A stale entry keeps serving if the refresh fails.
 */
@Component
public class TeacherEntitlements {

    private record Entry(Integer allowance, Instant loadedAt) {
    }

    private final OrgEntitlementClient client;
    private final Duration ttl;
    private final ConcurrentMap<Long, Entry> byOrg = new ConcurrentHashMap<>();

    public TeacherEntitlements(OrgEntitlementClient client,
                               @Value("${aulara.entitlement.cache-ttl-minutes:5}") long ttlMinutes) {
        this.client = client;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    /**
     * @param forceRefresh bypass the cache: used to confirm a refusal, so a school that has just upgraded is never
     *                     turned away on a stale limit
     */
    public Optional<Integer> allowanceFor(long organizationId, boolean forceRefresh) {
        Entry cached = byOrg.get(organizationId);
        if (!forceRefresh && cached != null && Instant.now().isBefore(cached.loadedAt().plus(ttl))) {
            return Optional.ofNullable(cached.allowance());
        }
        Optional<OrgEntitlementClient.Entitlements> fetched = client.fetch(organizationId);
        if (fetched.isPresent()) {
            Integer allowance = fetched.get().maxActiveTeachers();
            byOrg.put(organizationId, new Entry(allowance, Instant.now()));
            return Optional.ofNullable(allowance);
        }
        return cached == null ? Optional.empty() : Optional.ofNullable(cached.allowance());
    }

    /** Records a limit learned out of band (a plan-change feed, tests). */
    public void putAllowance(long organizationId, Integer allowance) {
        byOrg.put(organizationId, new Entry(allowance, Instant.now()));
    }

    /** Drops a school's cached limit (tests, and plan changes seen locally). */
    public void evict(long organizationId) {
        byOrg.remove(organizationId);
    }
}
