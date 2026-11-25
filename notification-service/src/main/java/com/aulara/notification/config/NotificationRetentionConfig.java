package com.aulara.notification.config;

import com.aulara.notification.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Notification retention (Phase 26): a MongoDB TTL index on {@code createdAt} so the bell collection
 * self-prunes — the unbounded-growth fix. Mongo deletes a document once it is older than the horizon
 * (default 18 months, configurable). Ensured at startup and idempotent; a horizon <em>change</em>
 * conflicts with the existing index and is logged for a manual rebuild rather than failing boot.
 */
@Component
public class NotificationRetentionConfig implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(NotificationRetentionConfig.class);
    private static final String INDEX_NAME = "ttl_notifications_created_at";

    private final MongoTemplate mongo;
    private final long retentionDays;

    public NotificationRetentionConfig(MongoTemplate mongo,
                                       @org.springframework.beans.factory.annotation.Value(
                                               "${aulara.notifications.retention-days:548}") long retentionDays) {
        this.mongo = mongo;
        this.retentionDays = retentionDays;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            mongo.indexOps(Notification.class).createIndex(
                    new Index().on("createdAt", Sort.Direction.ASC)
                            .named(INDEX_NAME)
                            .expire(Duration.ofDays(retentionDays)));
            log.info("notification retention: TTL index '{}' ensured on createdAt at {} days",
                    INDEX_NAME, retentionDays);
        } catch (RuntimeException ex) {
            log.warn("notification retention: TTL index not (re)created ({}). A retention-horizon change "
                    + "needs a manual index rebuild.", ex.toString());
        }
    }
}
