package com.aulara.common.outbox;

import com.aulara.common.event.DomainEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Transactional-outbox producer (BUILD_PLAN_V3 Phase 12): instead of publishing to the broker in the
 * request path — a dual write that can lose a money- or entitlement-relevant fact if the broker drops
 * between commit and publish — the event is written as a row in the <b>same</b> database transaction
 * as the domain change. Commit persists both atomically; a rollback discards both (no phantom event).
 *
 * <p>By construction this class holds no {@code RabbitTemplate}: the domain transaction physically
 * cannot contact the broker, so the commit never depends on broker availability. Delivery is the
 * separate job of {@link OutboxRepublisher}. Only the three money/entitlement services adopt this
 * (subscription, payment, organization); bell-grade producers stay publish-in-path by council decision.
 */
public class OutboxPublisher {

    private static final String INSERT = """
            INSERT INTO outbox_events
                (event_id, event_type, routing_key, payload, correlation_id, organization_id)
            VALUES (?, ?, ?, ?, ?, ?)""";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OutboxPublisher(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * Appends {@code event} to the outbox under {@code routingKey}, to be delivered after commit.
     * Must be called inside the domain transaction so it shares its atomic fate.
     */
    public void publish(String routingKey, DomainEvent event) {
        String payload = mapper.writeValueAsString(event);
        jdbc.update(INSERT, event.eventId(), event.getClass().getName(), routingKey, payload,
                event.correlationId(), event.organizationId());
    }
}
