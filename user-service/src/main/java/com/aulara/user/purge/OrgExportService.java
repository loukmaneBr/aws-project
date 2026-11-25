package com.aulara.user.purge;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/**
 * Per-tenant export from user_db (Phase 26): the org's people and their profiles/links, plus the
 * audit trail. The completeness guard proves this covers every tenant {@code @Entity}.
 */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("users", "users"),
            Map.entry("student_profiles", "student_profiles"),
            Map.entry("teacher_profiles", "teacher_profiles"),
            Map.entry("parent_student_links", "parent_student_links"),
            Map.entry("user_branches", "user_branches"),
            Map.entry("user_capabilities", "user_capabilities"),
            Map.entry("refresh_tokens", "refresh_tokens"),
            Map.entry("password_reset_tokens", "password_reset_tokens"),
            Map.entry("branches_ref", "branches_ref"),
            Map.entry("import_jobs", "import_jobs"),
            Map.entry("audit_log", "audit_log"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
