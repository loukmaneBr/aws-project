package com.aulara.common.time;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class OrgClockTest {

    // 2026-07-01T23:30:00Z — still July 1 in UTC, already July 2 in Asia/Tokyo (+09:00).
    private final OrgClock clock = new OrgClock(Clock.fixed(Instant.parse("2026-07-01T23:30:00Z"), ZoneOffset.UTC));

    @Test
    void todayDependsOnZone() {
        assertThat(clock.today(ZoneId.of("UTC"))).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(clock.today(ZoneId.of("Asia/Tokyo"))).isEqualTo(LocalDate.of(2026, 7, 2));
    }

    @Test
    void dayBoundsAreZoneRelative() {
        assertThat(clock.startOfToday(ZoneId.of("UTC"))).isEqualTo(LocalDateTime.of(2026, 7, 1, 0, 0));
        assertThat(clock.startOfTomorrow(ZoneId.of("UTC"))).isEqualTo(LocalDateTime.of(2026, 7, 2, 0, 0));
        assertThat(clock.startOfToday(ZoneId.of("Asia/Tokyo"))).isEqualTo(LocalDateTime.of(2026, 7, 2, 0, 0));
    }

    @Test
    void staticDayHelpers() {
        LocalDate date = LocalDate.of(2026, 7, 1);
        assertThat(OrgClock.startOfDay(date)).isEqualTo(LocalDateTime.of(2026, 7, 1, 0, 0));
        assertThat(OrgClock.endOfDayExclusive(date)).isEqualTo(LocalDateTime.of(2026, 7, 2, 0, 0));
    }
}
