package com.aulara.course.purge;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/** Per-tenant export from course_db (Phase 26): courses, groups, enrollments, the audit trail, and the branch read-model. */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("courses", "courses"),
            Map.entry("groups", "groups"),
            Map.entry("enrollments", "enrollments"),
            Map.entry("audit_log", "audit_log"),
            Map.entry("branch_refs", "branch_refs"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
