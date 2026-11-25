package com.aulara.session.service;

import com.aulara.common.time.OrgClock;
import com.aulara.session.repository.OrganizationRefRepository;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;

/**
 * Resolves an organization's timezone (from the registry read-model) and the day/week boundaries the
 * today / upcoming / past scopes and the "sessions today / this week" stats use. Sessions store
 * zone-less local datetimes, so "today" must be computed in the tenant's own zone (Phase 07). An
 * unknown org or timezone falls back to UTC.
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

    /** Current wall-clock time at the organization — the reference for deadlines on stored times. */
    public LocalDateTime now(long orgId) {
        return clock.now(zoneOf(orgId));
    }

    public LocalDateTime startOfToday(long orgId) {
        return clock.startOfToday(zoneOf(orgId));
    }

    public LocalDateTime startOfTomorrow(long orgId) {
        return clock.startOfTomorrow(zoneOf(orgId));
    }

    public LocalDateTime startOfWeek(long orgId) {
        return clock.today(zoneOf(orgId)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay();
    }

    private ZoneId safeZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (RuntimeException ex) {
            return ZoneOffset.UTC;
        }
    }
}
