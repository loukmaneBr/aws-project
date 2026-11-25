package com.aulara.subscription.purge;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Trusted-network org export (Phase 26), driven by organization-service's export orchestrator.
 * Under {@code /internal} — not gateway-routed, so reachable only inside the cluster.
 */
@RestController
@RequestMapping("/internal/export")
public class InternalExportController {

    private final OrgExportService export;

    public InternalExportController(OrgExportService export) {
        this.export = export;
    }

    @GetMapping
    public Map<String, List<Map<String, Object>>> export(@RequestParam long organizationId) {
        return export.export(organizationId);
    }
}
