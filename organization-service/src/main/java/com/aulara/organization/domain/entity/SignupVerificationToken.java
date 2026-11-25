package com.aulara.organization.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * A single-use, expiring email-verification token gating org activation (Phase 25). Only the SHA-256
 * hash of the token is stored — the raw token lives only in the emailed link — so a leaked table is
 * not a set of live activation links. {@code ownerUserId} is the INACTIVE owner provisioned in
 * user-service, activated when this token is redeemed.
 */
@Entity
@Table(name = "signup_verification_tokens")
public class SignupVerificationToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "owner_user_id")
    private Long ownerUserId;

    @Column(name = "owner_email", nullable = false)
    private String ownerEmail;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected SignupVerificationToken() {
        // for JPA
    }

    public SignupVerificationToken(Long organizationId, Long ownerUserId, String ownerEmail,
                                   String tokenHash, LocalDateTime expiresAt) {
        this.organizationId = organizationId;
        this.ownerUserId = ownerUserId;
        this.ownerEmail = ownerEmail;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.createdAt = LocalDateTime.now();
    }

    public boolean isUsable(LocalDateTime now) {
        return usedAt == null && expiresAt.isAfter(now);
    }

    public void markUsed() {
        this.usedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getOwnerUserId() {
        return ownerUserId;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public LocalDateTime getUsedAt() {
        return usedAt;
    }
}
