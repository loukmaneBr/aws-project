package com.aulara.session.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.dto.response.GenerationLedgerResponse;
import com.aulara.session.dto.response.GenerationRunSummary;
import com.aulara.session.service.GenerationService;
import com.aulara.session.service.TenantResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * On-demand generation and run visibility (Phase 22). The trigger gives "we just added Wednesday classes"
 * immediacy without waiting for the nightly job; the ledger endpoint shows what a run created, skipped for
 * a holiday, or blocked as a conflict — nothing is ever silent.
 */
@RestController
@RequestMapping("/api/generation")
public class GenerationController {

    private static final Role[] STAFF_PLUS = {Role.OWNER, Role.ORG_ADMIN, Role.BRANCH_MANAGER, Role.STAFF};

    private final GenerationService generation;
    private final TenantResolver tenant;
    private final CapabilityGuard capabilityGuard;

    public GenerationController(GenerationService generation, TenantResolver tenant,
                                CapabilityGuard capabilityGuard) {
        this.generation = generation;
        this.tenant = tenant;
        this.capabilityGuard = capabilityGuard;
    }

    /** Materialize this org's horizon now. Idempotent — safe to press twice. */
    @PostMapping("/trigger")
    public GenerationRunSummary trigger() {
        capabilityGuard.require(Capability.MANAGE_SESSIONS);
        return generation.generateForOrg(tenant.orgId());
    }

    @GetMapping("/ledger")
    public List<GenerationLedgerResponse> ledger(@RequestParam Long templateId) {
        CurrentUserContext.requireRole(STAFF_PLUS);
        return generation.ledgerFor(tenant.orgId(), templateId);
    }
}
