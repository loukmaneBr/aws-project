package com.aulara.session.purge;

import com.aulara.common.purge.OrgPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from session_db (Phase 26 offboarding purge):
 * attendance and change rows before their sessions, the generation ledger before its templates, then
 * rooms/holidays/read-models/infra. One transaction. sessions' self-references (make-up / supersede
 * chains) resolve within the single delete.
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
        counts.put("attendance_records", purge.deleteBy(organizationId, "attendance_records", "organization_id"));
        counts.put("attendance_corrections", purge.deleteBy(organizationId, "attendance_corrections", "organization_id"));
        counts.put("session_change_requests", purge.deleteBy(organizationId, "session_change_requests", "organization_id"));
        counts.put("generation_ledger", purge.deleteBy(organizationId, "generation_ledger", "organization_id"));
        counts.put("sessions", purge.deleteBy(organizationId, "sessions", "organization_id"));
        counts.put("schedule_templates", purge.deleteBy(organizationId, "schedule_templates", "organization_id"));
        counts.put("rooms", purge.deleteBy(organizationId, "rooms", "organization_id"));
        counts.put("org_holidays", purge.deleteBy(organizationId, "org_holidays", "organization_id"));
        counts.put("teacher_availability", purge.deleteBy(organizationId, "teacher_availability", "organization_id"));
        counts.put("branch_refs", purge.deleteBy(organizationId, "branch_refs", "organization_id"));
        counts.put("organizations_ref", purge.deleteBy(organizationId, "organizations_ref", "id"));
        counts.put("client_operations", purge.deleteBy(organizationId, "client_operations", "organization_id"));
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        counts.put("audit_log", purge.deleteBy(organizationId, "audit_log", "organization_id"));
        log.info("PURGE org {} session_db: {}", organizationId, counts);
        return counts;
    }
}
