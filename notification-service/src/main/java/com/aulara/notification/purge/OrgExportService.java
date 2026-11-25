package com.aulara.notification.purge;

import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.NotificationPreferences;
import com.aulara.notification.domain.OrganizationRef;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-tenant export from notification_db (Phase 26) — the Mongo counterpart to the relational export.
 * Reads the org's bell rows, delivery preferences, and the org read-model as raw {@link Document}s
 * (already JSON-ready column→value maps), so the bundle shape matches every other service. The inbox
 * dedup ledger is deliberately excluded: it is internal plumbing, not the tenant's data.
 */
@Service
public class OrgExportService {

    private final MongoTemplate mongo;

    public OrgExportService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        Query byOrg = Query.query(Criteria.where("organizationId").is(organizationId));
        Map<String, List<Map<String, Object>>> bundle = new LinkedHashMap<>();
        bundle.put("notifications", read(byOrg, Notification.class));
        bundle.put("notification_preferences", read(byOrg, NotificationPreferences.class));
        bundle.put("organizations_ref",
                read(Query.query(Criteria.where("_id").is(organizationId)), OrganizationRef.class));
        return bundle;
    }

    private List<Map<String, Object>> read(Query query, Class<?> collectionType) {
        List<Document> docs = mongo.find(query, Document.class, mongo.getCollectionName(collectionType));
        return new ArrayList<>(docs);
    }
}
