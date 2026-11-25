package com.aulara.organization.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.common.security.TenantContext;
import com.aulara.organization.client.UserDirectoryClient;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.InvoiceStatus;
import com.aulara.organization.dto.request.BranchRequest;
import com.aulara.organization.dto.request.UpdateOrganizationRequest;
import com.aulara.organization.dto.response.BranchResponse;
import com.aulara.organization.dto.response.InvoiceResponse;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.SaasSubscriptionResponse;
import com.aulara.organization.dto.response.TenantPlansResponse;
import com.aulara.organization.dto.response.UsageResponse;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.service.InvoiceService;
import com.aulara.organization.service.OrgUsageService;
import com.aulara.organization.service.PricingService;
import com.aulara.organization.service.SaasSubscriptionService;
import com.aulara.organization.service.TenantOrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The centre's own view of itself (Phase 17, R1-B/C) — the first tenant-facing surface on
 * organization-service. Everything is scoped to the caller's organization from the gateway-injected
 * {@code X-Org-Id}: there is no path here that names another tenant, which is what keeps this
 * separate from the platform console.
 *
 * <p>Branch management answers Scenario I, which until now had a data model but no endpoint.
 */
@RestController
@RequestMapping("/api/organization")
public class TenantOrganizationController {

    private final TenantOrganizationService tenants;
    private final SaasSubscriptionService subscriptions;
    private final OrgUsageService usage;
    private final PricingService pricing;
    private final com.aulara.organization.service.OffboardingService offboarding;
    private final com.aulara.organization.service.ExportService export;
    private final InvoiceService invoiceService;
    private final UserDirectoryClient userDirectory;

    public TenantOrganizationController(TenantOrganizationService tenants, SaasSubscriptionService subscriptions,
                                        OrgUsageService usage, PricingService pricing,
                                        com.aulara.organization.service.OffboardingService offboarding,
                                        com.aulara.organization.service.ExportService export,
                                        InvoiceService invoiceService, UserDirectoryClient userDirectory) {
        this.tenants = tenants;
        this.subscriptions = subscriptions;
        this.usage = usage;
        this.pricing = pricing;
        this.offboarding = offboarding;
        this.export = export;
        this.invoiceService = invoiceService;
        this.userDirectory = userDirectory;
    }

    /**
     * The OWNER requests to offboard their organization (Phase 26). Recorded and audited, but nothing
     * is destroyed and the org stays live — a platform operator must confirm before it is archived.
     */
    @PostMapping("/offboard")
    public ResponseEntity<Void> offboard() {
        CurrentUserContext.requireOwner();
        offboarding.request(currentOrg());
        return ResponseEntity.accepted().build();
    }

    /**
     * The OWNER exports their organization's complete data (Phase 26) — the portability counterpart to
     * offboarding. Assembles a cross-service bundle (manifest + every service's rows) scoped to the
     * caller's own org, and audits the export. OWNER-only: taking out the whole tenant's data is the
     * owner's prerogative, not an operator's.
     */
    @PostMapping("/export")
    public java.util.Map<String, Object> export() {
        CurrentUserContext.requireOwner();
        return export.export(currentOrg());
    }

    /** Admin-level roles manage the organization; staff and teachers do not. */
    private static CurrentUser requireOrgAdmin() {
        CurrentUser me = CurrentUserContext.require();
        if (!me.role().isAdminLevel()) {
            throw new ForbiddenException("Only the organization's owner or admin may manage it");
        }
        return me;
    }

    private static long currentOrg() {
        return TenantContext.require();
    }

    @GetMapping
    public OrganizationResponse get() {
        CurrentUserContext.require();
        long orgId = currentOrg();
        return OrganizationMapper.toResponse(tenants.require(orgId), tenants.branchesOf(orgId));
    }

    @PatchMapping
    public OrganizationResponse update(@Valid @RequestBody UpdateOrganizationRequest request) {
        CurrentUser me = requireOrgAdmin();
        long orgId = currentOrg();
        return OrganizationMapper.toResponse(tenants.updateAs(orgId, request, me.userId(), me.role() == Role.OWNER),
                tenants.branchesOf(orgId));
    }

    /**
     * What the owner sees about their own commercial standing. OWNER-only: a centre's admins run the
     * school, but the bill is the owner's business.
     */
    @GetMapping("/subscription")
    public SaasSubscriptionResponse subscription() {
        CurrentUser me = CurrentUserContext.require();
        if (me.role() != Role.OWNER) {
            throw new ForbiddenException("Only the organization's owner may view its subscription");
        }
        SaasSubscription subscription = subscriptions.requireByOrganization(currentOrg());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    /**
     * What the school owes Aulara: its own invoices, newest period first. OWNER-only, like the subscription. Drafts
     * are the operator's working papers and are never shown — an invoice exists for the owner once it is issued (and
     * stays, paid or voided, as the record). It is always the caller's own organization's list; no path names another.
     */
    @GetMapping("/invoices")
    public List<InvoiceResponse> invoices() {
        CurrentUser me = CurrentUserContext.require();
        if (me.role() != Role.OWNER) {
            throw new ForbiddenException("Only the organization's owner may view its invoices");
        }
        return invoiceService.listFor(currentOrg()).stream()
                .filter(invoice -> invoice.getStatus() != InvoiceStatus.DRAFT)
                .map(InvoiceResponse::of)
                .toList();
    }

    /**
     * Active students and teachers used against the plan's allowances (Phase 18 + the teacher limit). OWNER/ORG_ADMIN —
     * the people who would act on "you're approaching your limit". Enforcement itself lives at enrollment in
     * course-service and at teacher creation in user-service; this is the visibility that precedes it.
     */
    @GetMapping("/usage")
    public UsageResponse usage() {
        requireOrgAdmin();
        long orgId = currentOrg();
        Integer allowed = subscriptions.findAllowance(orgId).orElse(null);
        Long teachers = userDirectory.countsOf(orgId).map(counts -> counts.teachers()).orElse(null);
        return new UsageResponse(usage.usedStudents(orgId), allowed, teachers,
                subscriptions.findTeacherAllowance(orgId).orElse(null));
    }

    /**
     * The plan menu with the caller's current band and live usage (Phase I) — turns the enrollment
     * growth gate's {@code upgrade_required} into an actual upgrade path. OWNER/ORG_ADMIN: admins act on
     * capacity ("you're at 120 of 120"), even though changing the plan itself stays the owner's business.
     */
    @GetMapping("/plans")
    public TenantPlansResponse plans() {
        requireOrgAdmin();
        return pricing.tenantPlans(currentOrg());
    }

    // ------------------------------------------------------------------ branches

    @GetMapping("/branches")
    public List<BranchResponse> branches() {
        CurrentUserContext.require();
        return tenants.branchesOf(currentOrg()).stream().map(BranchResponse::of).toList();
    }

    @PostMapping("/branches")
    public ResponseEntity<BranchResponse> createBranch(@Valid @RequestBody BranchRequest request) {
        requireOrgAdmin();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(BranchResponse.of(tenants.createBranch(currentOrg(), request)));
    }

    @PutMapping("/branches/{branchId}")
    public BranchResponse updateBranch(@PathVariable Long branchId, @Valid @RequestBody BranchRequest request) {
        requireOrgAdmin();
        return BranchResponse.of(tenants.updateBranch(currentOrg(), branchId, request));
    }
}
