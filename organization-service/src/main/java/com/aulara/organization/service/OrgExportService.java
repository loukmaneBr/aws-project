package com.aulara.organization.service;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/**
 * Per-tenant export from organization_db (Phase 26) — the org's own record, its branches, commercial
 * standing, usage, and audit trail. The global catalog ({@code saas_plans}, {@code plan_bands}) is
 * shared across tenants and is never exported; the outbox/inbox ledgers are internal plumbing, not the
 * tenant's data, so they are excluded too.
 */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("organizations", "organizations:id"),
            Map.entry("branches", "branches"),
            Map.entry("saas_subscriptions", "saas_subscriptions"),
            Map.entry("invoices", "invoices"),
            Map.entry("org_active_enrollments", "org_active_enrollments"),
            Map.entry("org_usage", "org_usage"),
            Map.entry("signup_verification_tokens", "signup_verification_tokens"),
            Map.entry("organization_slug_history", "organization_slug_history"),
            Map.entry("audit_log", "audit_log"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> exportLocal(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
