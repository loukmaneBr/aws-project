package com.aulara.organization.service;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.organization.client.NotificationEmailClient;
import com.aulara.organization.client.UserProvisioningClient;
import com.aulara.organization.config.SignupProperties;
import com.aulara.organization.domain.entity.Branch;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.entity.SignupVerificationToken;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SignupReview;
import com.aulara.organization.dto.request.SignupRequest;
import com.aulara.organization.dto.response.SignupResponse;
import com.aulara.organization.exception.SignupException;
import com.aulara.organization.messaging.RegistryEventPublisher;
import com.aulara.organization.repository.BranchRepository;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.SignupVerificationTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

/**
 * The public-signup funnel (Phase 25): the phased amendment to no-public-registration — org-owner
 * signup only, email-verified, trial-provisioned. An org is created inert (PENDING_VERIFICATION: no
 * trial, no {@code OrganizationCreated} event, owner login disabled) and only comes alive when the
 * emailed token is redeemed. Cross-service calls (owner provisioning, email) sit outside the local DB
 * transactions; the never-activated purge is the safety net for any half-built shell.
 */
@Service
public class SignupService {

    private static final Logger log = LoggerFactory.getLogger(SignupService.class);
    private static final String DEFAULT_BRANCH_NAME = "Main";

    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final SignupVerificationTokenRepository tokens;
    private final SlugValidator slugValidator;
    private final DisposableEmailDenylist denylist;
    private final SaasSubscriptionService saasSubscriptions;
    private final RegistryEventPublisher events;
    private final UserProvisioningClient userProvisioning;
    private final NotificationEmailClient notificationEmail;
    private final SignupProperties properties;
    private final TransactionTemplate txn;

    public SignupService(OrganizationRepository organizations, BranchRepository branches,
                         SignupVerificationTokenRepository tokens, SlugValidator slugValidator,
                         DisposableEmailDenylist denylist, SaasSubscriptionService saasSubscriptions,
                         RegistryEventPublisher events, UserProvisioningClient userProvisioning,
                         NotificationEmailClient notificationEmail, SignupProperties properties,
                         PlatformTransactionManager transactionManager) {
        this.organizations = organizations;
        this.branches = branches;
        this.tokens = tokens;
        this.slugValidator = slugValidator;
        this.denylist = denylist;
        this.saasSubscriptions = saasSubscriptions;
        this.events = events;
        this.userProvisioning = userProvisioning;
        this.notificationEmail = notificationEmail;
        this.properties = properties;
        this.txn = new TransactionTemplate(transactionManager);
    }

    public SignupResponse signup(SignupRequest request) {
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        slugValidator.validate(slug); // format + reserved-word rules → 400 on failure
        String timezone = request.timezone().trim();
        validateTimezone(timezone);
        String email = request.ownerEmail().trim().toLowerCase(Locale.ROOT);
        if (denylist.isDisposable(email)) {
            throw new SignupException(HttpStatus.BAD_REQUEST, "disposable_email",
                    "disposable email domains are not accepted");
        }
        // slug availability is an inherent oracle; it is the explicit, machine-readable error the
        // funnel needs, blunted by the gateway's per-IP throttle and logged.
        if (organizations.existsBySlug(slug)) {
            log.info("FUNNEL signup rejected: slug '{}' already taken", slug);
            throw new SignupException(HttpStatus.CONFLICT, "slug_taken", "slug already in use: " + slug);
        }

        // 1) The PENDING shell (org + default branch), committed locally — no trial, no events yet.
        Long orgId = txn.execute(status -> {
            Organization org = organizations.save(new Organization(
                    slug, request.orgName().trim(), timezone, OrganizationStatus.PENDING_VERIFICATION));
            branches.save(new Branch(org.getId(), DEFAULT_BRANCH_NAME, null));
            return org.getId();
        });

        // 2) Provision the INACTIVE owner in user-service. On failure, remove the shell so the slug
        //    frees immediately rather than waiting for the purge.
        long ownerUserId;
        try {
            ownerUserId = userProvisioning.provisionOwner(
                    orgId, request.ownerName().trim(), email, request.ownerPassword());
        } catch (RuntimeException ex) {
            // H5: the provision may actually have succeeded with its response lost (a timeout), so reclaim
            // any INACTIVE owner it created before we drop the shell. Without this the compensation deletes
            // the org locally while an orphaned owner lingers in user-service that no purge can reach (the
            // purge job only sweeps still-PENDING orgs — and this one is gone). Best-effort and idempotent:
            // purgePendingOwners is a no-op when the provision truly failed, and user-service's
            // provisionOwner is itself idempotent, so a later retry re-creates cleanly.
            try {
                userProvisioning.purgePendingOwners(orgId);
            } catch (RuntimeException reclaimFailed) {
                log.warn("FUNNEL signup: could not reclaim a possibly-provisioned owner for org {} during "
                        + "compensation — a user row may be orphaned: {}", orgId, reclaimFailed.toString());
            }
            txn.executeWithoutResult(status -> {
                branches.findByOrganizationId(orgId).forEach(branches::delete);
                organizations.deleteById(orgId);
            });
            log.warn("FUNNEL signup: owner provisioning failed for slug {} — shell removed: {}", slug, ex.toString());
            throw new SignupException(HttpStatus.BAD_GATEWAY, "owner_provisioning_failed",
                    "could not create the owner account; please try again");
        }

        // 3) Mint + store the verification token (only its hash is persisted).
        String rawToken = SignupTokens.generate();
        txn.executeWithoutResult(status -> tokens.save(new SignupVerificationToken(
                orgId, ownerUserId, email, SignupTokens.hash(rawToken),
                LocalDateTime.now().plusHours(properties.getTokenTtlHours()))));

        // 4) Email the activation link (best-effort; a transient failure is covered by resend).
        notificationEmail.sendVerification(email, orgId, verifyLink(rawToken));
        log.info("FUNNEL signup: org {} (slug {}) PENDING_VERIFICATION, owner {}", orgId, slug, ownerUserId);
        return new SignupResponse("pending_verification", slug);
    }

    /**
     * Redeems a verification token: the org comes alive (TRIAL + trial subscription + the deferred
     * {@code OrganizationCreated} event) and its owner's login is enabled. Atomic — the owner
     * activation is the last step, so any failure rolls the whole activation back and the (unused)
     * token can be retried.
     */
    @Transactional
    public SignupResponse verify(String rawToken) {
        SignupVerificationToken token = tokens.findByTokenHash(SignupTokens.hash(rawToken))
                .filter(t -> t.isUsable(LocalDateTime.now()))
                .orElseThrow(() -> new SignupException(HttpStatus.BAD_REQUEST, "verification_expired",
                        "this verification link is invalid or has expired"));
        Organization org = organizations.findById(token.getOrganizationId())
                .filter(o -> o.getStatus() == OrganizationStatus.PENDING_VERIFICATION)
                .orElseThrow(() -> new SignupException(HttpStatus.BAD_REQUEST, "verification_expired",
                        "this verification link is invalid or has expired"));

        return complete(org, token);
    }

    /**
     * Support tool: the platform vouches for the owner's email (PA-09 support). Same outcome as redeeming the emailed
     * link: the school activates, or, when approval is required, starts waiting for a decision.
     */
    @Transactional
    public SignupResponse verifyByPlatform(Long organizationId) {
        Organization org = organizations.findById(organizationId)
                .filter(o -> o.getStatus() == OrganizationStatus.PENDING_VERIFICATION)
                .orElseThrow(() -> new SignupException(HttpStatus.CONFLICT, "not_pending",
                        "this school is not waiting for verification"));
        SignupVerificationToken token = tokens.findFirstByOrganizationIdOrderByCreatedAtDesc(organizationId)
                .orElseThrow(() -> new SignupException(HttpStatus.CONFLICT, "no_owner",
                        "this signup has no owner account to activate"));
        return complete(org, token);
    }

    private SignupResponse complete(Organization org, SignupVerificationToken token) {
        if (org.getSignupReview() == SignupReview.PENDING) {
            token.markUsed();
            return new SignupResponse("pending_review", org.getSlug()); // idempotent: already waiting
        }
        if (properties.isRequireApproval()) {
            // The owner proved their email; the school now waits, inert, for a platform decision.
            org.markEmailVerified(true);
            token.markUsed();
            log.info("FUNNEL verify: org {} (slug {}) email verified, awaiting platform review",
                    org.getId(), org.getSlug());
            return new SignupResponse("pending_review", org.getSlug());
        }
        activate(org, token.getOwnerUserId());
        token.markUsed();
        log.info("FUNNEL verify: org {} (slug {}) activated TRIAL, owner {} enabled",
                org.getId(), org.getSlug(), token.getOwnerUserId());
        return new SignupResponse("trialing", org.getSlug());
    }

    /**
     * Brings a verified shell to life: TRIAL + trial subscription + the deferred {@code OrganizationCreated} event and
     * its branches, then the owner's login. Shared by the automatic path above and the platform's approval. The owner
     * activation is the last step, so any failure rolls the whole activation back.
     */
    @Transactional
    public void activate(Organization org, Long ownerUserId) {
        org.changeStatus(OrganizationStatus.TRIAL);
        saasSubscriptions.startTrial(org.getId());
        // OrganizationCreated fires now, not at PENDING — downstream services materialize only real orgs.
        events.publishOrganizationCreated(new OrganizationCreatedEvent(
                org.getId(), org.getSlug(), org.getName(), org.getTimezone(), org.getStatus().name()));
        for (Branch branch : branches.findByOrganizationId(org.getId())) {
            events.publishBranchCreated(new BranchCreatedEvent(org.getId(), branch.getId(), branch.getName()));
        }
        userProvisioning.activateOwner(org.getId(), ownerUserId);
    }

    /**
     * Removes one never-activated shell (owner accounts in user-service, then tokens, branches and the org row). Used
     * by the purge job and by a platform rejection.
     */
    public void removeShell(Long orgId) {
        userProvisioning.purgePendingOwners(orgId); // best-effort, cross-service
        txn.executeWithoutResult(status -> {
            tokens.deleteByOrganizationId(orgId);
            branches.findByOrganizationId(orgId).forEach(branches::delete);
            organizations.deleteById(orgId);
        });
    }

    public String loginLink(String slug) {
        return properties.getLoginLinkBase() + "?school=" + slug;
    }

    public boolean requiresApproval() {
        return properties.isRequireApproval();
    }

    /** Re-sends a verification email for a pending org. Enumeration-safe: always reports pending. */
    public SignupResponse resend(String slugRaw) {
        String slug = slugRaw.trim().toLowerCase(Locale.ROOT);
        organizations.findBySlug(slug)
                .filter(o -> o.getStatus() == OrganizationStatus.PENDING_VERIFICATION)
                .flatMap(o -> tokens.findFirstByOrganizationIdOrderByCreatedAtDesc(o.getId()))
                .ifPresent(previous -> {
                    String rawToken = SignupTokens.generate();
                    txn.executeWithoutResult(status -> tokens.save(new SignupVerificationToken(
                            previous.getOrganizationId(), previous.getOwnerUserId(), previous.getOwnerEmail(),
                            SignupTokens.hash(rawToken),
                            LocalDateTime.now().plusHours(properties.getTokenTtlHours()))));
                    notificationEmail.sendVerification(
                            previous.getOwnerEmail(), previous.getOrganizationId(), verifyLink(rawToken));
                    log.info("FUNNEL resend: org {} (slug {}) new verification token issued",
                            previous.getOrganizationId(), slug);
                });
        return new SignupResponse("pending_verification", slug);
    }

    /**
     * Purges never-activated shells older than the horizon (Phase 25): their owner accounts in
     * user-service, then their tokens, branches and the org row. Empty PENDING shells are trivially
     * deletable — this leaves no residue from junk signups. Each org in its own transaction.
     */
    public int purgeNeverActivated(LocalDateTime cutoff) {
        List<Organization> stale = organizations.findByStatusAndCreatedAtBefore(
                OrganizationStatus.PENDING_VERIFICATION, cutoff);
        int purged = 0;
        for (Organization org : stale) {
            if (org.getSignupReview() == SignupReview.PENDING) {
                continue; // a verified school waiting for a platform decision is not "never activated"
            }
            Long orgId = org.getId();
            try {
                removeShell(orgId);
                purged++;
            } catch (RuntimeException ex) {
                log.error("purge: could not remove pending org {}: {}", orgId, ex.toString());
            }
        }
        if (purged > 0) {
            log.info("purge: removed {} never-activated organization(s) older than {}", purged, cutoff);
        }
        return purged;
    }

    private String verifyLink(String rawToken) {
        return properties.getVerifyLinkBase() + "?token=" + rawToken;
    }

    private void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw new BadRequestException("invalid timezone: " + timezone);
        }
    }
}
