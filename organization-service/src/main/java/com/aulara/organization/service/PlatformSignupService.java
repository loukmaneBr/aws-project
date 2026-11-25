package com.aulara.organization.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.audit.PlatformAuditNotes;
import com.aulara.organization.client.NotificationEmailClient;
import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.entity.SignupVerificationToken;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SignupReview;
import com.aulara.organization.dto.response.PlatformConsoleDtos.SignupRow;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.SignupVerificationTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

/**
 * The platform's review of self-service school signups (matrix rows PA-09 .. PA-11). With
 * {@code aulara.signup.require-approval} on, a school whose owner verified their email waits here, inert, until the
 * operator approves it (it goes live on a trial) or rejects it (its shell is removed and the owner is told why).
 */
@Service
public class PlatformSignupService {

    private static final Logger log = LoggerFactory.getLogger(PlatformSignupService.class);

    private final OrganizationRepository organizations;
    private final SignupVerificationTokenRepository tokens;
    private final SignupService signup;
    private final NotificationEmailClient email;

    public PlatformSignupService(OrganizationRepository organizations, SignupVerificationTokenRepository tokens,
                                 SignupService signup, NotificationEmailClient email) {
        this.organizations = organizations;
        this.tokens = tokens;
        this.signup = signup;
        this.email = email;
    }

    /** {@code state}: AWAITING_REVIEW (default), UNVERIFIED (email not confirmed yet) or ALL. */
    @Transactional(readOnly = true)
    public List<SignupRow> queue(String state) {
        String wanted = state == null || state.isBlank() ? "AWAITING_REVIEW" : state.trim().toUpperCase();
        List<Organization> found = new ArrayList<>();
        if (wanted.equals("AWAITING_REVIEW") || wanted.equals("ALL")) {
            found.addAll(organizations.findBySignupReviewOrderByCreatedAtAsc(SignupReview.PENDING));
        }
        if (wanted.equals("UNVERIFIED") || wanted.equals("ALL")) {
            found.addAll(organizations.findByStatusAndSignupReviewOrderByCreatedAtAsc(
                    OrganizationStatus.PENDING_VERIFICATION, SignupReview.NONE));
        }
        if (!List.of("AWAITING_REVIEW", "UNVERIFIED", "ALL").contains(wanted)) {
            throw new BadRequestException("state must be AWAITING_REVIEW, UNVERIFIED or ALL");
        }
        return found.stream().map(this::row).toList();
    }

    /** Support tool: the platform vouches for the owner's email, so the signup moves on without the emailed link. */
    @Transactional
    public SignupRow markVerified(Long organizationId) {
        Organization org = require(organizationId);
        PlatformAuditNotes.organization(org.getId(), org.getSlug());
        var result = signup.verifyByPlatform(organizationId);
        PlatformAuditNotes.note("email marked verified -> " + result.status());
        return row(organizations.findById(organizationId).orElse(org));
    }

    @Transactional
    public SignupRow approve(Long organizationId, String note) {
        Organization org = requirePending(organizationId);
        PlatformAuditNotes.organization(org.getId(), org.getSlug());
        SignupVerificationToken token = ownerToken(organizationId);
        signup.activate(org, token.getOwnerUserId());
        org.decideSignup(SignupReview.APPROVED, blankToNull(note));
        PlatformAuditNotes.note("signup approved" + (blankToNull(note) == null ? "" : ": " + note.trim()));
        String ownerEmail = token.getOwnerEmail();
        String orgName = org.getName();
        String loginLink = signup.loginLink(org.getSlug());
        afterCommit(() -> email.sendSignupDecision(ownerEmail, orgName, true, null, loginLink));
        log.info("PLATFORM signup approved: org {} ({})", org.getId(), org.getSlug());
        return row(org);
    }

    @Transactional
    public void reject(Long organizationId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("A reason is required to reject a signup");
        }
        Organization org = organizations.findById(organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("Signup", organizationId));
        if (org.getStatus() != OrganizationStatus.PENDING_VERIFICATION) {
            throw new ConflictException("Only a signup that has not gone live can be rejected");
        }
        PlatformAuditNotes.organization(org.getId(), org.getSlug());
        String ownerEmail = tokens.findFirstByOrganizationIdOrderByCreatedAtDesc(organizationId)
                .map(SignupVerificationToken::getOwnerEmail).orElse(null);
        String orgName = org.getName();
        signup.removeShell(organizationId);
        PlatformAuditNotes.note("signup rejected: " + reason.trim());
        if (ownerEmail != null) {
            afterCommit(() -> email.sendSignupDecision(ownerEmail, orgName, false, reason.trim(), null));
        }
        log.info("PLATFORM signup rejected: org {} ({})", organizationId, orgName);
    }

    private SignupRow row(Organization org) {
        String ownerEmail = tokens.findFirstByOrganizationIdOrderByCreatedAtDesc(org.getId())
                .map(SignupVerificationToken::getOwnerEmail).orElse(null);
        String state = org.getSignupReview() == SignupReview.PENDING ? "AWAITING_REVIEW"
                : org.getStatus() == OrganizationStatus.PENDING_VERIFICATION ? "UNVERIFIED"
                : org.getSignupReview() == SignupReview.APPROVED ? "APPROVED" : "LIVE";
        return new SignupRow(org.getId(), org.getSlug(), org.getName(), org.getTimezone(), ownerEmail, state,
                org.getCreatedAt(), org.getSignupEmailVerifiedAt());
    }

    private Organization require(Long id) {
        return organizations.findById(id).orElseThrow(() -> new ResourceNotFoundException("Signup", id));
    }

    private Organization requirePending(Long id) {
        Organization org = require(id);
        if (org.getSignupReview() != SignupReview.PENDING) {
            throw new ConflictException("This signup is not waiting for a decision");
        }
        return org;
    }

    private SignupVerificationToken ownerToken(Long organizationId) {
        return tokens.findFirstByOrganizationIdOrderByCreatedAtDesc(organizationId)
                .orElseThrow(() -> new ConflictException("This signup has no owner account to activate"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
