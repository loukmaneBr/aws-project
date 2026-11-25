package com.aulara.organization.service;

import com.aulara.organization.audit.PlatformAuditNotes;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.client.PurgeClient;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.OrganizationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The offboarding pipeline (Phase 26): OWNER request → platform archive (ARCHIVED = instant lockout,
 * data intact) → retention window → purge (every service's rows, then the org itself) → attestation.
 * Dual-control: the OWNER asks and the platform confirms — no single actor can erase a tenant.
 */
@Service
public class OffboardingService {

    private static final Logger log = LoggerFactory.getLogger(OffboardingService.class);

    /** Every domain service holding tenant data — walked child-of-org first, organization-service last. */
    private static final List<String> REMOTE_SERVICES = List.of(
            "user-service", "course-service", "session-service",
            "payment-service", "subscription-service", "notification-service");

    private final OrganizationRepository organizations;
    private final OrgPurgeService localPurge;
    private final PurgeClient purgeClient;
    private final RegistryEventPublisher events;
    private final AuditRecorder audit;
    private final int retentionDays;

    public OffboardingService(OrganizationRepository organizations, OrgPurgeService localPurge,
                              PurgeClient purgeClient, RegistryEventPublisher events, AuditRecorder audit,
                              @Value("${aulara.offboarding.retention-days:90}") int retentionDays) {
        this.organizations = organizations;
        this.localPurge = localPurge;
        this.purgeClient = purgeClient;
        this.events = events;
        this.audit = audit;
        this.retentionDays = retentionDays;
    }

    /** OWNER-initiated request — recorded, nothing destroyed, the org stays fully live. */
    @Transactional
    public void request(long organizationId) {
        Organization org = require(organizationId);
        if (org.getStatus() == OrganizationStatus.ARCHIVED) {
            throw new ConflictException("organization " + organizationId + " is already archived");
        }
        org.requestOffboarding();
        audit.recordFor(organizationId, "organization.offboard_requested", "Organization", organizationId,
                "owner requested offboarding", null);
        log.info("OFFBOARD requested: org {}", organizationId);
    }

    /** Platform confirmation — requires the owner's request (dual-control) → ARCHIVED, instant lockout. */
    @Transactional
    public void confirmArchive(long organizationId) {
        Organization org = require(organizationId);
        if (org.getStatus() == OrganizationStatus.ARCHIVED) {
            return; // idempotent
        }
        if (org.getOffboardRequestedAt() == null) {
            throw new ConflictException("offboarding was not requested by the organization's owner");
        }
        org.archive();
        // Tell the registry so every service marks the org ARCHIVED — logins are refused from now.
        events.publishOrganizationUpdated(new OrganizationUpdatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        audit.recordFor(organizationId, "organization.archived", "Organization", organizationId,
                "archived — offboarding confirmed by platform", null);
        PlatformAuditNotes.note("offboarding confirmed: archived, retention " + retentionDays + " days");
        log.info("OFFBOARD archived: org {} (retention {} days)", organizationId, retentionDays);
    }

    /**
     * Purges an ARCHIVED org across every service, then locally (org row last), then attests. Not one
     * transaction — cross-service — so a service failure aborts before the local delete and the org
     * stays ARCHIVED for the next run: a purge is never left half-done.
     */
    public Map<String, Integer> purgeNow(long organizationId) {
        Organization org = require(organizationId);
        if (org.getStatus() != OrganizationStatus.ARCHIVED) {
            throw new ConflictException("only an ARCHIVED organization can be purged (org " + organizationId + ")");
        }
        for (String service : REMOTE_SERVICES) {
            Object counts = purgeClient.purge(service, organizationId);
            log.info("PURGE org {} {} -> {}", organizationId, service, counts);
        }
        Map<String, Integer> local = localPurge.purgeLocal(organizationId);
        PlatformAuditNotes.note("school purged across all services");
        // Attestation — logged, not evented (nothing should consume a purge).
        log.info("ATTESTATION org {} PURGED across all services; organization_db {} at {}",
                organizationId, local, LocalDateTime.now());
        return local;
    }

    /** Nightly sweep: ARCHIVED orgs past the retention window are purged. Each in isolation. */
    public int purgeDueArchived(LocalDateTime now) {
        LocalDateTime cutoff = now.minusDays(retentionDays);
        List<Organization> due = organizations.findByStatusAndArchivedAtBefore(OrganizationStatus.ARCHIVED, cutoff);
        int purged = 0;
        for (Organization org : due) {
            try {
                purgeNow(org.getId());
                purged++;
            } catch (RuntimeException ex) {
                log.error("offboarding purge failed for org {} (will retry next run): {}",
                        org.getId(), ex.toString());
            }
        }
        return purged;
    }

    private Organization require(long organizationId) {
        return organizations.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization", organizationId));
    }
}
