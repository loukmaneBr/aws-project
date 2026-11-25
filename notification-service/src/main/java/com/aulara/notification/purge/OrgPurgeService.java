package com.aulara.notification.purge;

import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.NotificationPreferences;
import com.aulara.notification.domain.OrganizationRef;
import com.aulara.notification.inbox.ProcessedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from notification_db (Phase 26 offboarding purge) —
 * Mongo included, as the plan requires. Bell rows, preferences, the inbox, and the org read-model.
 * Each {@code remove} is atomic per collection; the purge is idempotent, so a re-run clears any
 * remainder.
 */
@Service
public class OrgPurgeService {

    private static final Logger log = LoggerFactory.getLogger(OrgPurgeService.class);

    private final MongoTemplate mongo;

    public OrgPurgeService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Map<String, Long> purge(long organizationId) {
        Query byOrg = Query.query(Criteria.where("organizationId").is(organizationId));
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("notifications", mongo.remove(byOrg, Notification.class).getDeletedCount());
        counts.put("notification_preferences", mongo.remove(byOrg, NotificationPreferences.class).getDeletedCount());
        counts.put("processed_events", mongo.remove(byOrg, ProcessedEvent.class).getDeletedCount());
        counts.put("organizations_ref", mongo.remove(
                Query.query(Criteria.where("_id").is(organizationId)), OrganizationRef.class).getDeletedCount());
        log.info("PURGE org {} notification_db: {}", organizationId, counts);
        return counts;
    }
}
