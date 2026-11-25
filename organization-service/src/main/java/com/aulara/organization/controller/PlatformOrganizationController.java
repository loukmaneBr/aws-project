package com.aulara.organization.controller;

import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.request.ProvisionSchoolOwnerRequest;
import com.aulara.organization.dto.request.UpdateOrganizationStatusRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.OwnerProvisionedResponse;
import com.aulara.organization.service.OrganizationService;
import com.aulara.organization.service.PlatformOwnerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Cross-tenant provisioning API. Access is gated to {@code PLATFORM_ADMIN} by
 * {@link com.aulara.organization.security.PlatformAuthFilter} — there is no tenant context here by
 * design; this is the one platform-scoped surface (BUILD_PLAN_V3 ADR-004).
 */
@RestController
@RequestMapping("/api/platform/organizations")
public class PlatformOrganizationController {

    private final OrganizationService service;
    private final com.aulara.organization.service.OffboardingService offboarding;
    private final PlatformOwnerService owners;

    public PlatformOrganizationController(OrganizationService service,
                                          com.aulara.organization.service.OffboardingService offboarding,
                                          PlatformOwnerService owners) {
        this.service = service;
        this.offboarding = offboarding;
        this.owners = owners;
    }

    /** Gives a school the platform created its first, active OWNER (able to log in immediately). */
    @PostMapping("/{id}/owner")
    public ResponseEntity<OwnerProvisionedResponse> provisionOwner(@PathVariable Long id,
                                                                    @Valid @RequestBody ProvisionSchoolOwnerRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(owners.provisionOwner(id, request));
    }

    /** Dual-control confirm: the platform archives an org the OWNER asked to offboard (instant lockout). */
    @PostMapping("/{id}/offboard/confirm")
    public ResponseEntity<Void> confirmOffboard(@PathVariable Long id) {
        offboarding.confirmArchive(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Purges an ARCHIVED org across every service and locally, returning the local attestation counts.
     * The nightly job does this automatically once the retention window elapses; this is the expedited
     * platform trigger.
     */
    @PostMapping("/{id}/purge")
    public java.util.Map<String, Integer> purge(@PathVariable Long id) {
        return offboarding.purgeNow(id);
    }

    @PostMapping
    public ResponseEntity<OrganizationResponse> create(@Valid @RequestBody CreateOrganizationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PatchMapping("/{id}/status")
    public OrganizationResponse updateStatus(@PathVariable Long id,
                                             @Valid @RequestBody UpdateOrganizationStatusRequest request) {
        return service.updateStatus(id, request.status());
    }

    @GetMapping
    public List<OrganizationResponse> list(
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            com.aulara.organization.domain.enums.OrganizationStatus status) {
        return service.list(status);
    }

    @GetMapping("/{id}")
    public OrganizationResponse get(@PathVariable Long id) {
        return service.get(id);
    }
}
