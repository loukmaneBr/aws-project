package com.aulara.subscription.purge;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/**
 * Per-tenant export from subscription_db (Phase 26): every tenant-owned family as JSON-ready rows.
 * The completeness guard proves this list covers every {@code @Entity} carrying an organizationId.
 */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("subscriptions", "subscriptions"),
            Map.entry("renewal_requests", "renewal_requests"),
            Map.entry("unentitled_attendance", "unentitled_attendance"),
            Map.entry("processed_attendance", "processed_attendance"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
