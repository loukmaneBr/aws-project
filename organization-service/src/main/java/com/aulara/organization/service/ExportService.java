package com.aulara.organization.service;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.client.ExportClient;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Assembles one organization's complete data bundle (Phase 26) — the owner's right to take their data
 * out. Walks the same set of services as the offboarding purge, so export and erasure cover exactly
 * the same footprint: what can be handed over is precisely what can be deleted. A single service
 * failure aborts the whole export (a partial bundle is never passed off as complete).
 *
 * <p>The bundle is a manifest (org, timestamp, services, schema) plus, per service, that service's
 * families of JSON-ready rows. organization-service's own data is read locally; the rest over the
 * trusted-network {@code /internal/export} endpoints.
 */
@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);

    static final String SCHEMA = "aulara.org-export.v1";
    static final String LOCAL_SERVICE = "organization-service";

    /** The same footprint the offboarding purge walks — kept in lock-step deliberately. */
    private static final List<String> REMOTE_SERVICES = List.of(
            "user-service", "course-service", "session-service",
            "payment-service", "subscription-service", "notification-service");

    private final OrganizationRepository organizations;
    private final OrgExportService localExport;
    private final ExportClient exportClient;
    private final AuditRecorder audit;

    public ExportService(OrganizationRepository organizations, OrgExportService localExport,
                         ExportClient exportClient, AuditRecorder audit) {
        this.organizations = organizations;
        this.localExport = localExport;
        this.exportClient = exportClient;
        this.audit = audit;
    }

    /** The full, cross-service bundle for one org. Requires the org to exist; audited on completion. */
    public Map<String, Object> export(long organizationId) {
        if (!organizations.existsById(organizationId)) {
            throw new ResourceNotFoundException("Organization", organizationId);
        }

        Map<String, Map<String, List<Map<String, Object>>>> data = new LinkedHashMap<>();
        data.put(LOCAL_SERVICE, localExport.exportLocal(organizationId));
        for (String service : REMOTE_SERVICES) {
            data.put(service, exportClient.export(service, organizationId));
        }

        long totalRows = data.values().stream()
                .flatMap(families -> families.values().stream())
                .mapToLong(List::size).sum();

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", SCHEMA);
        manifest.put("organizationId", organizationId);
        manifest.put("generatedAt", Instant.now().toString());
        manifest.put("services", data.keySet());
        manifest.put("totalRows", totalRows);

        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("manifest", manifest);
        bundle.put("data", data);

        audit.recordFor(organizationId, "organization.exported", "Organization", organizationId,
                "owner exported organization data (" + totalRows + " rows across " + data.size() + " services)",
                null);
        log.info("EXPORT org {}: {} rows across {} services", organizationId, totalRows, data.size());
        return bundle;
    }
}
