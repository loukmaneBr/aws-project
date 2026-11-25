package com.aulara.subscription.purge;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Trusted-network org purge (Phase 26), driven by organization-service's offboarding orchestrator.
 * Under {@code /internal} — not gateway-routed, so reachable only inside the cluster.
 */
@RestController
@RequestMapping("/internal/purge")
public class InternalPurgeController {

    private final OrgPurgeService purge;

    public InternalPurgeController(OrgPurgeService purge) {
        this.purge = purge;
    }

    @DeleteMapping
    public Map<String, Integer> purge(@RequestParam long organizationId) {
        return purge.purge(organizationId);
    }
}
