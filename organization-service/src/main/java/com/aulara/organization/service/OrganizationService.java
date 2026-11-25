package com.aulara.organization.service;

import com.aulara.organization.audit.PlatformAuditNotes;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.entity.Branch;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.mapper.OrganizationMapper;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.BranchRepository;
import com.aulara.organization.repository.OrganizationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;

@Service
public class OrganizationService {

    private static final String DEFAULT_BRANCH_NAME = "Main";

    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final SlugValidator slugValidator;
    private final SaasSubscriptionService saasSubscriptions;
    private final RegistryEventPublisher events;
    private final AuditRecorder audit;

    public OrganizationService(OrganizationRepository organizations, BranchRepository branches,
                               SlugValidator slugValidator, RegistryEventPublisher events,
                               SaasSubscriptionService saasSubscriptions, AuditRecorder audit) {
        this.organizations = organizations;
        this.branches = branches;
        this.slugValidator = slugValidator;
        this.saasSubscriptions = saasSubscriptions;
        this.events = events;
        this.audit = audit;
    }

    /** Provision a new tenant: a TRIAL organization plus its default branch, both evented. */
    @Transactional
    public OrganizationResponse create(CreateOrganizationRequest request) {
        String slug = request.slug().trim().toLowerCase();
        slugValidator.validate(slug);
        if (organizations.existsBySlug(slug)) {
            throw new ConflictException("slug already in use: " + slug);
        }
        String timezone = request.timezone().trim();
        validateTimezone(timezone);

        Organization org = organizations.save(
                new Organization(slug, request.name().trim(), timezone, OrganizationStatus.TRIAL));

        // Private by default: a platform-provisioned centre is NOT auto-listed in the public directory. Public
        // discovery stays strictly opt-in (the owner's publicListed switch — Settings, or PATCH /api/organization),
        // and the operator/auth surfaces never depend on publicListed (the auth<->directory decoupling). The
        // platform console lists every school through the authenticated search regardless of public listing, so
        // nothing here needs the centre to be public. Self-service signup likewise stays private via SignupService.

        String branchName = (request.defaultBranchName() == null || request.defaultBranchName().isBlank())
                ? DEFAULT_BRANCH_NAME : request.defaultBranchName().trim();
        Branch branch = branches.save(new Branch(org.getId(), branchName, null));

        // A newly provisioned centre starts evaluating (Phase 17). The trial's own transition event
        // is published by the lifecycle; this shares the provisioning transaction, so a centre can
        // never exist without a commercial record.
        saasSubscriptions.startTrial(org.getId());

        events.publishOrganizationCreated(new OrganizationCreatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        events.publishBranchCreated(new BranchCreatedEvent(org.getId(), branch.getId(), branch.getName()));

        PlatformAuditNotes.organization(org.getId(), org.getSlug());
        PlatformAuditNotes.note("school created");
        return OrganizationMapper.toResponse(org, List.of(branch));
    }

    /**
     * Platform status transition between the live states (TRIAL, ACTIVE, PAST_DUE, SUSPENDED). Two states are not
     * reachable from here, on purpose: ARCHIVED (terminal) is entered only by the owner-requests / platform-confirms
     * offboarding, so the platform cannot lock a school out and start its purge clock unilaterally; and an
     * unconfirmed signup shell (PENDING_VERIFICATION) is activated only through the signup queue, so it cannot skip
     * email verification and review.
     */
    @Transactional
    public OrganizationResponse updateStatus(Long id, OrganizationStatus status) {
        Organization org = require(id);
        if (org.getStatus() == OrganizationStatus.ARCHIVED) {
            throw new ConflictException("organization " + id + " is archived (terminal)");
        }
        if (status == OrganizationStatus.ARCHIVED) {
            throw new BadRequestException("A school is archived only through offboarding: the owner requests it and "
                    + "the platform confirms it");
        }
        if (status == OrganizationStatus.PENDING_VERIFICATION) {
            throw new BadRequestException("PENDING_VERIFICATION is the state of an unconfirmed signup; it cannot be set");
        }
        if (org.getStatus() == OrganizationStatus.PENDING_VERIFICATION) {
            throw new ConflictException("This is an unconfirmed signup: approve or reject it in the signup queue");
        }
        OrganizationStatus previous = org.getStatus();
        org.changeStatus(status);
        PlatformAuditNotes.note("status " + previous + " -> " + status);
        audit.recordFor(org.getId(), "organization.status_changed", "Organization", org.getId(),
                "status " + previous + " -> " + status, null);
        events.publishOrganizationUpdated(new OrganizationUpdatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        return OrganizationMapper.toResponse(org, branches.findByOrganizationId(id));
    }

    @Transactional(readOnly = true)
    public List<OrganizationResponse> list() {
        return list(null);
    }

    /** Platform list, optionally filtered by lifecycle status — the operator's funnel view (Phase 25). */
    @Transactional(readOnly = true)
    public List<OrganizationResponse> list(OrganizationStatus status) {
        List<Organization> found = status == null ? organizations.findAll() : organizations.findByStatus(status);
        return found.stream()
                .map(o -> OrganizationMapper.toResponse(o, branches.findByOrganizationId(o.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrganizationResponse get(Long id) {
        return OrganizationMapper.toResponse(require(id), branches.findByOrganizationId(id));
    }

    private Organization require(Long id) {
        return organizations.findById(id).orElseThrow(() -> new ResourceNotFoundException("Organization", id));
    }

    private void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw new BadRequestException("invalid timezone: " + timezone);
        }
    }
}
