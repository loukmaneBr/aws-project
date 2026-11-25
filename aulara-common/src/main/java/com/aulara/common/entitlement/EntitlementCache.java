package com.aulara.common.entitlement;

import java.time.Duration;
import java.time.Instant;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * A local, in-memory view of each organization's entitlements (Phase 18) — currently the active-student
 * allowance. Fed by {@code SaasSubscriptionChanged} events, with a TTL that tells the caller when to
 * refresh from the control plane.
 *
 * <p><b>Fail-open is the whole point.</b> {@link #allowanceFor} returns empty when the allowance is
 * unknown, and the enforcement caller reads "empty" as "allow". A tutoring centre must be able to run
 * its day — mark attendance, enrol a student — even when the billing service is unreachable; the worst
 * acceptable outcome of a control-plane outage is a missed upsell, never a blocked classroom. An
 * unknown allowance is therefore permissive by design, not by accident.
 *
 * <p>The counter this gate reads (distinct active students) is the enforcing service's own
 * authoritative data; only the <em>allowance</em> comes from here. So a stale cache can only ever make
 * the gate too lenient for a window, never wrongly block — which is the safe direction.
 */
public class EntitlementCache {

    private record Entry(int maxActiveStudents, Instant loadedAt) {
    }

    private final ConcurrentMap<Long, Entry> byOrg = new ConcurrentHashMap<>();
    private final Duration ttl;

    public EntitlementCache(Duration ttl) {
        this.ttl = ttl;
    }

    /** Records an org's active-student allowance (from a SaasSubscriptionChanged event or a pull). */
    public void putAllowance(long organizationId, int maxActiveStudents) {
        byOrg.put(organizationId, new Entry(maxActiveStudents, Instant.now()));
    }

    /** The org's active-student allowance, or empty when unknown — which the caller treats as "allow". */
    public OptionalInt allowanceFor(long organizationId) {
        Entry entry = byOrg.get(organizationId);
        return entry == null ? OptionalInt.empty() : OptionalInt.of(entry.maxActiveStudents());
    }

    /** True when the org's allowance is missing or older than the TTL — a hint to refresh, not to block. */
    public boolean isStale(long organizationId) {
        Entry entry = byOrg.get(organizationId);
        return entry == null || Instant.now().isAfter(entry.loadedAt().plus(ttl));
    }
}
