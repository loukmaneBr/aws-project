package com.aulara.user.service;

import com.aulara.common.error.AuthErrorCode;
import com.aulara.user.domain.entity.RefreshToken;
import com.aulara.user.exception.RefreshTokenException;
import com.aulara.user.repository.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * The refresh-token lifecycle (Phase 14): issue per login, rotate on every refresh, and revoke a whole
 * family the moment a rotated token is presented again.
 *
 * <p><b>Why rotation + reuse detection.</b> A refresh token is long-lived, so a stolen one is worth
 * far more than an access token. Rotating on every use means a stolen token is only useful until the
 * legitimate client refreshes once — and when either party then presents the superseded token, that
 * is proof of compromise: the family (that device's whole login) is revoked immediately. The thief and
 * the victim are both signed out, which is the correct, safe outcome.
 *
 * <p>Only SHA-256 hashes are stored; the plaintext exists solely in the response to the client. The
 * token itself is 256 bits from {@link SecureRandom}, so it needs no slow KDF (unlike a password, it
 * is not guessable).
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final RefreshTokenRepository tokens;
    private final Duration refreshTtl;
    private final int maxFamiliesPerUser;

    public RefreshTokenService(RefreshTokenRepository tokens,
                               @Value("${aulara.security.refresh.ttl-days:30}") int refreshTtlDays,
                               @Value("${aulara.security.refresh.max-devices:5}") int maxFamiliesPerUser) {
        this.tokens = tokens;
        this.refreshTtl = Duration.ofDays(refreshTtlDays);
        this.maxFamiliesPerUser = maxFamiliesPerUser;
    }

    /** A freshly minted refresh token: the plaintext (returned to the client once) and its family. */
    public record Issued(String token, UUID familyId) {
    }

    /** The outcome of a successful rotation — a new token plus the identity it re-authenticates. */
    public record Rotated(String token, UUID familyId, Long userId, Long organizationId) {
    }

    // ------------------------------------------------------------------ issue

    /** Starts a new family (one login = one device) and enforces the per-user device cap. */
    @Transactional
    public Issued issueNewFamily(Long userId, Long organizationId) {
        evictOldestFamiliesOverCap(userId);
        Issued issued = persist(UUID.randomUUID(), userId, organizationId);
        log.info("auth: refresh issued for user {} (family {})", userId, issued.familyId());
        return issued;
    }

    /**
     * Keeps the newest {@code maxFamiliesPerUser - 1} families alive so the incoming login fits within
     * the cap; least-recently-used devices are signed out first.
     */
    private void evictOldestFamiliesOverCap(Long userId) {
        List<UUID> families = tokens.activeFamiliesLeastRecentFirst(userId, Instant.now());
        int excess = families.size() - (maxFamiliesPerUser - 1);
        for (int i = 0; i < excess && i < families.size(); i++) {
            tokens.revokeFamily(families.get(i));
            log.info("auth: device cap reached for user {} — revoked least-recent family {}",
                    userId, families.get(i));
        }
    }

    private Issued persist(UUID familyId, Long userId, Long organizationId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = ENCODER.encodeToString(raw);
        tokens.save(new RefreshToken(familyId, hash(token), userId, organizationId,
                Instant.now().plus(refreshTtl)));
        return new Issued(token, familyId);
    }

    // ----------------------------------------------------------------- rotate

    /**
     * Exchanges a refresh token for its successor. Reuse of an already-rotated token revokes the whole
     * family (and is logged as a security event); a revoked or expired token is refused with the code
     * that tells the client to sign in again.
     */
    // noRollbackFor is load-bearing, not a style choice: the reuse path revokes the family and *then*
    // throws. Under the default rollback-on-RuntimeException the revocation would be undone by the
    // very exception that reports it, leaving the stolen family alive — the exact opposite of the
    // intent. Refusals must commit their side effects.
    @Transactional(noRollbackFor = RefreshTokenException.class)
    public Rotated rotate(String presentedToken) {
        if (presentedToken == null || presentedToken.isBlank()) {
            throw new RefreshTokenException(AuthErrorCode.REFRESH_INVALID, "Refresh token is required");
        }
        // Locked read: concurrent presentations of the same token must be serialised, so the second
        // one sees it already rotated and is caught as reuse instead of quietly minting a successor.
        RefreshToken current = tokens.findByTokenHashForUpdate(hash(presentedToken))
                .orElseThrow(() -> new RefreshTokenException(
                        AuthErrorCode.REFRESH_INVALID, "Refresh token is not recognized"));

        if (current.isRotated()) {
            // Proof of compromise: this token was already exchanged. Kill the entire device family.
            tokens.revokeFamily(current.getFamilyId());
            log.warn("auth: refresh REUSE detected for user {} — family {} revoked",
                    current.getUserId(), current.getFamilyId());
            throw new RefreshTokenException(AuthErrorCode.REFRESH_REUSED,
                    "Refresh token was already used; this session has been revoked");
        }
        if (current.isRevoked()) {
            throw new RefreshTokenException(AuthErrorCode.REFRESH_REVOKED,
                    "This session has been revoked; sign in again");
        }
        if (current.isExpired(Instant.now())) {
            throw new RefreshTokenException(AuthErrorCode.REFRESH_EXPIRED,
                    "Refresh token has expired; sign in again");
        }

        current.markRotated();
        Issued successor = persist(current.getFamilyId(), current.getUserId(), current.getOrganizationId());
        log.info("auth: refresh rotated for user {} (family {})", current.getUserId(), current.getFamilyId());
        return new Rotated(successor.token(), current.getFamilyId(),
                current.getUserId(), current.getOrganizationId());
    }

    // ---------------------------------------------------------------- revoke

    /** Signs out one device (logout, or the family behind a presented token). */
    @Transactional
    public void revokeFamilyOf(String presentedToken) {
        if (presentedToken == null || presentedToken.isBlank()) {
            return;
        }
        tokens.findByTokenHash(hash(presentedToken)).ifPresent(token -> {
            tokens.revokeFamily(token.getFamilyId());
            log.info("auth: family {} revoked (logout) for user {}", token.getFamilyId(), token.getUserId());
        });
    }

    /**
     * Signs out every device of a user — deactivation. This is the DB-side compensation for the
     * Redis blacklist failing open: even if Redis is down, no new access token can be minted, so the
     * lockout is complete within one access-token lifetime (1h worst case).
     */
    @Transactional
    public void revokeAllFamiliesOf(Long userId) {
        int revoked = tokens.revokeAllOfUser(userId);
        if (revoked > 0) {
            log.info("auth: all {} refresh tokens revoked for user {}", revoked, userId);
        }
    }

    /** Signs out the user's other devices, keeping the caller's — an authenticated password change. */
    @Transactional
    public void revokeOtherFamiliesOf(Long userId, UUID keepFamilyId) {
        UUID keep = keepFamilyId != null ? keepFamilyId : UUID.randomUUID(); // no family kept
        int revoked = tokens.revokeAllOfUserExceptFamily(userId, keep);
        if (revoked > 0) {
            log.info("auth: {} refresh tokens revoked on password change for user {} (kept family {})",
                    revoked, userId, keepFamilyId);
        }
    }

    /** The family a presented token belongs to, if it is known — used to keep the caller's session. */
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> familyOf(String presentedToken) {
        if (presentedToken == null || presentedToken.isBlank()) {
            return java.util.Optional.empty();
        }
        return tokens.findByTokenHash(hash(presentedToken)).map(RefreshToken::getFamilyId);
    }

    /** Nightly retention: expired rows carry no authority and are removed. */
    @Transactional
    public int purgeExpiredBefore(Instant cutoff) {
        return tokens.deleteExpiredBefore(cutoff);
    }

    // ------------------------------------------------------------------ hash

    static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required but unavailable", e);
        }
    }
}
