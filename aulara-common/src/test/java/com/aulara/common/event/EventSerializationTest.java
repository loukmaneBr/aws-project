package com.aulara.common.event;

import com.aulara.common.security.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves every event record survives a JSON round-trip with the Jackson (3.x) that Spring Boot ships
 * — including the envelope-v2 fields and {@code java.time} — and, crucially, that the schema
 * tolerates evolution in both directions: a v2 consumer reads a legacy (pre-envelope) payload, and
 * a consumer reads a payload carrying unknown future fields. Producers and consumers share these
 * exact record classes, so field names cannot drift.
 */
class EventSerializationTest {

    private static final UUID EID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final Instant TS = Instant.parse("2026-07-01T18:30:00Z");
    private static final Long ORG = 1L;
    private static final String COR = "corr-12345678";
    private static final int VER = 1;
    private static final LocalDateTime LDT = LocalDateTime.of(2026, 7, 1, 18, 30);
    private static final LocalDateTime LDT2 = LocalDateTime.of(2026, 7, 3, 18, 30);

    private final ObjectMapper mapper = new ObjectMapper();
    private final ObjectMapper lenient = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @BeforeEach
    void isolateContext() {
        TenantContext.clear();
        MDC.clear();
    }

    private <T> T roundTrip(T event, Class<T> type) {
        return mapper.readValue(mapper.writeValueAsString(event), type);
    }

    // ---- canonical round-trips (full envelope) -----------------------------------------------

    @Test
    void attendanceMarkedRoundTrips() {
        var event = new AttendanceMarkedEvent(EID, TS, ORG, COR, VER, 10L, 5L, 20L, List.of(30L, 31L), "ABSENT");
        assertThat(roundTrip(event, AttendanceMarkedEvent.class)).isEqualTo(event);
    }

    @Test
    void changeRequestDecidedRoundTrips() {
        var event = new ChangeRequestDecidedEvent(EID, TS, ORG, COR, VER, 5L, 1L, 2L, "English B2", 10L,
                "RESCHEDULE", "APPROVED");
        assertThat(roundTrip(event, ChangeRequestDecidedEvent.class)).isEqualTo(event);
    }

    @Test
    void sessionCreatedRoundTrips() {
        var event = new SessionCreatedEvent(EID, TS, ORG, COR, VER, 1L, 2L, "English B2", 10L, LDT);
        assertThat(roundTrip(event, SessionCreatedEvent.class)).isEqualTo(event);
    }

    @Test
    void sessionCancelledRoundTrips() {
        var event = new SessionCancelledEvent(EID, TS, ORG, COR, VER, 1L, 2L, "English B2", LDT, List.of(3L, 4L));
        assertThat(roundTrip(event, SessionCancelledEvent.class)).isEqualTo(event);
    }

    @Test
    void sessionRescheduledRoundTrips() {
        var event = new SessionRescheduledEvent(EID, TS, ORG, COR, VER, 1L, 5L, 2L, "English B2", LDT, LDT2,
                List.of(9L));
        assertThat(roundTrip(event, SessionRescheduledEvent.class)).isEqualTo(event);
    }

    @Test
    void subscriptionExpiredRoundTrips() {
        var event = new SubscriptionExpiredEvent(EID, TS, ORG, COR, VER, 40L, 20L, List.of(30L, 31L));
        assertThat(roundTrip(event, SubscriptionExpiredEvent.class)).isEqualTo(event);
    }

    @Test
    void subscriptionExpiringSoonRoundTrips() {
        var event = new SubscriptionExpiringSoonEvent(EID, TS, ORG, COR, VER, 40L, 20L, LocalDate.of(2026, 7, 4),
                2, List.of(30L));
        assertThat(roundTrip(event, SubscriptionExpiringSoonEvent.class)).isEqualTo(event);
    }

    @Test
    void paymentRecordedRoundTrips() {
        var event = new PaymentRecordedEvent(EID, TS, ORG, COR, VER, 7L, 40L, 20L,
                new java.math.BigDecimal("150.00"), "CASH", LocalDate.of(2026, 7, 8), List.of(11L));
        assertThat(roundTrip(event, PaymentRecordedEvent.class)).isEqualTo(event);
    }

    @Test
    void enrollmentUsageEventsRoundTrip() {
        var activated = new EnrollmentActivatedEvent(EID, TS, ORG, COR, VER, 20L, 100L);
        assertThat(roundTrip(activated, EnrollmentActivatedEvent.class)).isEqualTo(activated);

        var ended = new EnrollmentEndedEvent(EID, TS, ORG, COR, VER, 20L, 100L);
        assertThat(roundTrip(ended, EnrollmentEndedEvent.class)).isEqualTo(ended);

        var credits = new CreditsConsumedEvent(EID, TS, ORG, COR, VER, 5, "sms");
        assertThat(roundTrip(credits, CreditsConsumedEvent.class)).isEqualTo(credits);
    }

    @Test
    void saasSubscriptionChangedRoundTrips() {
        var event = new SaasSubscriptionChangedEvent(EID, TS, ORG, COR, VER, "TRIALING", "PAST_DUE",
                "MEDIUM", 150, LocalDate.of(2026, 8, 5), "trial lapsed");
        assertThat(roundTrip(event, SaasSubscriptionChangedEvent.class)).isEqualTo(event);
    }

    @Test
    void saasBillingReminderRoundTrips() {
        var event = new SaasBillingReminderEvent(EID, TS, ORG, COR, VER, "TRIAL_ENDING",
                LocalDate.of(2026, 8, 12), 7);
        assertThat(roundTrip(event, SaasBillingReminderEvent.class)).isEqualTo(event);
    }

    @Test
    void renewalEventsRoundTrip() {
        var requested = new RenewalRequestedEvent(EID, TS, ORG, COR, VER, 1L, 40L, 20L, 30L);
        assertThat(roundTrip(requested, RenewalRequestedEvent.class)).isEqualTo(requested);

        var decided = new RenewalDecidedEvent(EID, TS, ORG, COR, VER, 1L, 40L, 41L, 20L, 30L, "APPROVED");
        assertThat(roundTrip(decided, RenewalDecidedEvent.class)).isEqualTo(decided);
    }

    // ---- producer-side envelope population ----------------------------------------------------

    @Test
    void producerConstructorPopulatesEnvelope() {
        var event = new AttendanceMarkedEvent(10L, 20L, List.of(30L), "PRESENT");
        assertThat(event.eventId()).isNotNull();
        assertThat(event.occurredAt()).isNotNull();
        assertThat(event.eventVersion()).isEqualTo(EventEnvelope.CURRENT_VERSION);
        assertThat(event.organizationId()).isNull();  // no tenant context in a plain unit test
        assertThat(event.correlationId()).isNull();   // no correlation id in scope
    }

    @Test
    void producerConstructorReadsTenantAndCorrelationContext() {
        TenantContext.set(77L);
        MDC.put("correlationId", "flow-abcdef12");
        try {
            var event = new AttendanceMarkedEvent(10L, 20L, List.of(30L), "PRESENT");
            assertThat(event.organizationId()).isEqualTo(77L);
            assertThat(event.correlationId()).isEqualTo("flow-abcdef12");
        } finally {
            TenantContext.clear();
            MDC.clear();
        }
    }

    // ---- evolution tolerance (both directions) ------------------------------------------------

    @Test
    void legacyPayloadWithoutEnvelopeDeserializesAsVersionZero() {
        String legacyJson = "{\"sessionId\":10,\"studentId\":20,\"recipientIds\":[30,31],\"status\":\"ABSENT\"}";
        var event = mapper.readValue(legacyJson, AttendanceMarkedEvent.class);
        assertThat(event.eventId()).isNull();
        assertThat(event.occurredAt()).isNull();
        assertThat(event.organizationId()).isNull();
        assertThat(event.correlationId()).isNull();
        assertThat(event.eventVersion()).isNull();      // null == legacy (no envelope), by contract
        assertThat(event.sessionId()).isEqualTo(10L);   // payload still read correctly
        assertThat(event.status()).isEqualTo("ABSENT");
    }

    @Test
    void unknownFutureFieldIsTolerated() {
        String futureJson = "{\"sessionId\":10,\"studentId\":20,\"status\":\"PRESENT\","
                + "\"futureField\":\"added in a later version\"}";
        var event = lenient.readValue(futureJson, AttendanceMarkedEvent.class);
        assertThat(event.sessionId()).isEqualTo(10L);
        assertThat(event.status()).isEqualTo("PRESENT");
    }
}
