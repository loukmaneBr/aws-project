package com.aulara.session.purge;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/** Per-tenant export from session_db (Phase 26): the whole scheduling + attendance footprint. */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("sessions", "sessions"),
            Map.entry("attendance_records", "attendance_records"),
            Map.entry("attendance_corrections", "attendance_corrections"),
            Map.entry("session_change_requests", "session_change_requests"),
            Map.entry("schedule_templates", "schedule_templates"),
            Map.entry("generation_ledger", "generation_ledger"),
            Map.entry("rooms", "rooms"),
            Map.entry("org_holidays", "org_holidays"),
            Map.entry("teacher_availability", "teacher_availability"),
            Map.entry("branch_refs", "branch_refs"),
            Map.entry("audit_log", "audit_log"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
