package com.aulara.user.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One issued refresh token (Phase 14). A {@code familyId} is one device/login: refreshing rotates the
 * current token and inserts its successor in the same family. Only the SHA-256 {@code tokenHash} is
 * stored — the plaintext exists solely in the response to the client.
 *
 * <p>State machine: <b>active</b> ({@code rotatedAt} null, not revoked) → <b>rotated</b> (a successor
 * exists) → <b>revoked</b>. Presenting an already-rotated token is reuse: the whole family is revoked.
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(nullable = false)
    private boolean revoked;

    protected RefreshToken() {
        // for JPA
    }

    public RefreshToken(UUID familyId, String tokenHash, Long userId, Long organizationId, Instant expiresAt) {
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.userId = userId;
        this.organizationId = organizationId;
        this.issuedAt = Instant.now();
        this.expiresAt = expiresAt;
        this.revoked = false;
    }

    public Long getId() {
        return id;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRotatedAt() {
        return rotatedAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    /** Already exchanged for a successor — presenting it again is reuse. */
    public boolean isRotated() {
        return rotatedAt != null;
    }

    public boolean isExpired(Instant now) {
        return expiresAt.isBefore(now);
    }

    /** Usable exactly once: active, unrotated, unrevoked and unexpired. */
    public boolean isUsable(Instant now) {
        return !revoked && !isRotated() && !isExpired(now);
    }

    public void markRotated() {
        this.rotatedAt = Instant.now();
    }

    public void revoke() {
        this.revoked = true;
    }
}
