package com.aulara.payment.service;

import com.aulara.common.time.OrgClock;
import com.aulara.payment.repository.OrganizationRefRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Resolves an organization's timezone from the local registry read-model and derives "today" in that
 * zone (L11). Charge due dates, overdue/aging, a payment's not-in-the-future rule and the receipt-number
 * year are per-org calendar facts, so they must be judged against the tenant's own date rather than the
 * host's. An org not yet in the read-model, or with an unknown timezone, falls back to UTC — the same
 * safe default the other services use.
 */
@Component
public class OrgTime {

    private final OrganizationRefRepository orgs;
    private final OrgClock clock;

    public OrgTime(OrganizationRefRepository orgs, OrgClock clock) {
        this.orgs = orgs;
        this.clock = clock;
    }

    public ZoneId zoneOf(long orgId) {
        return orgs.findById(orgId).map(ref -> safeZone(ref.getTimezone())).orElse(ZoneOffset.UTC);
    }

    /** The current calendar date at the organization. */
    public LocalDate today(long orgId) {
        return clock.today(zoneOf(orgId));
    }

    private ZoneId safeZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (RuntimeException ex) {
            return ZoneOffset.UTC;
        }
    }
}
