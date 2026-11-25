package com.aulara.notification.inbox;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

/**
 * Inbox record: one document per (consumer, eventId) handled. The composite string {@code _id}
 * ({@code consumer:eventId}) makes an exact message redelivery collide on insert, so the database —
 * not application logic — is the arbiter of "seen already": the MongoDB equivalent of the relational
 * {@code UNIQUE(consumer, event_id)} constraint. {@code organizationId} rides along for ops queries.
 */
@Document(collection = "processed_events")
public class ProcessedEvent {

    @Id
    private String id;

    private String consumer;
    // Stored as a String, not a raw UUID: the driver's uuidRepresentation is UNSPECIFIED (Boot's
    // default), under which encoding a java.util.UUID throws. The string form is also index-friendly
    // and human-readable in ops queries; the _id already carries the same value.
    private String eventId;
    private Long organizationId;
    private Instant processedAt;

    protected ProcessedEvent() {
        // for the mapping framework
    }

    public ProcessedEvent(String consumer, UUID eventId, Long organizationId) {
        this.id = consumer + ":" + eventId;
        this.consumer = consumer;
        this.eventId = eventId.toString();
        this.organizationId = organizationId;
        this.processedAt = Instant.now();
    }

    public String getConsumer() {
        return consumer;
    }

    public String getEventId() {
        return eventId;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
