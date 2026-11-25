package com.aulara.notification.config;

import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.NotificationPreferences;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * MongoDB has no Flyway, so the expand→backfill→contract of Phase 09 runs here at startup: any
 * document written before tenancy (no {@code organizationId}) belongs to the single existing center,
 * organization #1. Idempotent — it only touches documents still missing the field, so a fresh or
 * already-migrated database is a no-op.
 */
@Component
public class TenancyBackfillRunner implements ApplicationRunner {

    private static final long DEFAULT_ORG_ID = 1L;
    private static final Logger log = LoggerFactory.getLogger(TenancyBackfillRunner.class);

    private final MongoTemplate mongo;

    public TenancyBackfillRunner(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        long notifications = backfill(Notification.class);
        long preferences = backfill(NotificationPreferences.class);
        if (notifications > 0 || preferences > 0) {
            log.info("tenancy backfill: tagged {} notifications and {} preferences with organization #{}",
                    notifications, preferences, DEFAULT_ORG_ID);
        }
    }

    private long backfill(Class<?> collectionType) {
        Query untagged = Query.query(Criteria.where("organizationId").exists(false));
        Update tag = Update.update("organizationId", DEFAULT_ORG_ID);
        return mongo.updateMulti(untagged, tag, collectionType).getModifiedCount();
    }
}
