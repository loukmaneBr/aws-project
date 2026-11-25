package com.aulara.course.purge;

import com.aulara.common.purge.OrgPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from course_db (Phase 26 offboarding purge), child →
 * parent (enrollments before courses), returning per-table counts. One transaction.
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
        counts.put("enrollments", purge.deleteBy(organizationId, "enrollments", "organization_id"));
        counts.put("groups", purge.deleteBy(organizationId, "groups", "organization_id"));
        counts.put("courses", purge.deleteBy(organizationId, "courses", "organization_id"));
        counts.put("audit_log", purge.deleteBy(organizationId, "audit_log", "organization_id"));
        counts.put("branch_refs", purge.deleteBy(organizationId, "branch_refs", "organization_id"));
        counts.put("organizations_ref", purge.deleteBy(organizationId, "organizations_ref", "id"));
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        log.info("PURGE org {} course_db: {}", organizationId, counts);
        return counts;
    }
}
