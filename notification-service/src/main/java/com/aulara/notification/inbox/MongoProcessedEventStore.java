package com.aulara.notification.inbox;

import com.aulara.common.inbox.ProcessedEventStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * MongoDB {@link ProcessedEventStore} — notification-service has no JDBC. An {@code insert} into the
 * {@code processed_events} collection whose {@code _id} is {@code consumer:eventId}: a duplicate
 * delivery collides on the primary key and is reported as already-processed (insert, never save, so
 * a collision throws instead of overwriting).
 *
 * <p>Deliberately un-transacted: notification is a bell-grade consumer (the council keeps it
 * publish-in-path in Phase 12). M5: the consumer now records the marker <b>after</b> a successful
 * fan-out (see {@code NotificationEventConsumers}) rather than claim-first, so a thrown handler is
 * not marked processed and RabbitMQ retry/DLQ can redeliver it instead of silently dropping the
 * notification. {@link #isProcessed} is the pre-delivery dedupe read; {@link #markProcessed} remains
 * the atomic claim whose unique {@code _id} decides the concurrent-redelivery race (a rare duplicate
 * bell is acceptable; a lost one was not). Money-relevant durability still lives in the Phase 12 outbox.
 */
@Component
public class MongoProcessedEventStore implements ProcessedEventStore {

    private final MongoTemplate mongo;

    public MongoProcessedEventStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public boolean markProcessed(String consumer, UUID eventId, Long organizationId) {
        try {
            mongo.insert(new ProcessedEvent(consumer, eventId, organizationId));
            return true;
        } catch (DuplicateKeyException alreadyProcessed) {
            return false;
        }
    }

    /** @return true if {@code (consumer, eventId)} was already recorded — the pre-delivery dedupe read. */
    public boolean isProcessed(String consumer, UUID eventId) {
        return mongo.exists(Query.query(Criteria.where("_id").is(consumer + ":" + eventId)), ProcessedEvent.class);
    }
}
