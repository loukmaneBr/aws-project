package com.aulara.user.purge;

import com.aulara.common.purge.OrgPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from user_db (Phase 26 offboarding purge): all
 * per-user rows before the users themselves, then the read-models and infra tables. One transaction.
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
        // Children of users first.
        counts.put("student_profiles", purge.deleteBy(organizationId, "student_profiles", "organization_id"));
        counts.put("teacher_profiles", purge.deleteBy(organizationId, "teacher_profiles", "organization_id"));
        counts.put("parent_student_links", purge.deleteBy(organizationId, "parent_student_links", "organization_id"));
        counts.put("user_branches", purge.deleteBy(organizationId, "user_branches", "organization_id"));
        counts.put("user_capabilities", purge.deleteBy(organizationId, "user_capabilities", "organization_id"));
        counts.put("refresh_tokens", purge.deleteBy(organizationId, "refresh_tokens", "organization_id"));
        counts.put("password_reset_tokens", purge.deleteBy(organizationId, "password_reset_tokens", "organization_id"));
        counts.put("users", purge.deleteBy(organizationId, "users", "organization_id"));
        // Read-models + infra.
        counts.put("branches_ref", purge.deleteBy(organizationId, "branches_ref", "organization_id"));
        counts.put("organizations_ref", purge.deleteBy(organizationId, "organizations_ref", "id"));
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        counts.put("import_jobs", purge.deleteBy(organizationId, "import_jobs", "organization_id"));
        counts.put("audit_log", purge.deleteBy(organizationId, "audit_log", "organization_id"));
        log.info("PURGE org {} user_db: {}", organizationId, counts);
        return counts;
    }
}
