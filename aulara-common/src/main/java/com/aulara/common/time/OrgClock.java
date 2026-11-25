package com.aulara.common.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Resolves "today" and day boundaries in an organization's own timezone. The domain stores
 * zone-less {@link LocalDateTime} (a session at 18:00 means 18:00 wall-clock at its center), so
 * scope queries such as today / upcoming / past must compute their bounds against the tenant's
 * zone rather than the host's — the multi-tenant correctness fix (BUILD_PLAN_V3 Phase 01, consumed
 * by session-service in Phase 07).
 *
 * <p>Stateless; the {@link Clock} is injectable so tests can pin an instant.
 */
public final class OrgClock {

    private final Clock clock;

    public OrgClock() {
        this(Clock.systemUTC());
    }

    public OrgClock(Clock clock) {
        this.clock = clock;
    }

    /** The current calendar date in {@code zone}. */
    public LocalDate today(ZoneId zone) {
        return LocalDate.now(clock.withZone(zone));
    }

    /**
     * The current wall-clock instant in {@code zone}, as the zone-less local datetime the domain
     * stores. Used where a deadline is compared against a stored session time — a correction window
     * closing "7 days after the session ended" must mean 7 days at the centre, not at the host.
     */
    public LocalDateTime now(ZoneId zone) {
        return LocalDateTime.now(clock.withZone(zone));
    }

    /** Inclusive start of today (00:00) in {@code zone}, as a zone-less local datetime. */
    public LocalDateTime startOfToday(ZoneId zone) {
        return today(zone).atStartOfDay();
    }

    /** Exclusive end of today (00:00 tomorrow) in {@code zone}, as a zone-less local datetime. */
    public LocalDateTime startOfTomorrow(ZoneId zone) {
        return today(zone).plusDays(1).atStartOfDay();
    }

    /** Inclusive start of the day {@code date}. */
    public static LocalDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay();
    }

    /** Exclusive end of the day {@code date} (start of the next day). */
    public static LocalDateTime endOfDayExclusive(LocalDate date) {
        return date.plusDays(1).atStartOfDay();
    }
}
