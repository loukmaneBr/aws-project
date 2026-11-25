package com.aulara.subscription.purge;

import com.aulara.common.purge.OrgPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from subscription_db (Phase 26 offboarding purge),
 * child → parent so intra-service FKs hold, returning per-table counts for the attestation. The whole
 * cascade is one transaction.
 */
@Service
public class OrgPurgeService {

    private static final Logger log = LoggerFactory.getLogger(OrgPurgeService.class);

    private final OrgPurge purge;

    public OrgPurgeService(DataSource dataSource) {
        this.purge = new OrgPurge(dataSource);
    }

    @Transactional
    public Map<String, Integer> purge(long organizationId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("renewal_requests", purge.deleteBy(organizationId, "renewal_requests", "organization_id"));
        counts.put("subscriptions", purge.deleteBy(organizationId, "subscriptions", "organization_id"));
        counts.put("unentitled_attendance", purge.deleteBy(organizationId, "unentitled_attendance", "organization_id"));
        counts.put("processed_attendance", purge.deleteBy(organizationId, "processed_attendance", "organization_id"));
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        counts.put("outbox_events", purge.deleteBy(organizationId, "outbox_events", "organization_id"));
        log.info("PURGE org {} subscription_db: {}", organizationId, counts);
        return counts;
    }
}
