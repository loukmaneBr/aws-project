package com.aulara.user.repository;

import com.aulara.user.domain.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Row-locking lookup used by rotation. Two refreshes presenting the same token concurrently would
     * otherwise both read it as un-rotated and both mint a successor — a thief racing the legitimate
     * client would get a valid token without ever tripping reuse detection. The lock serialises them,
     * so the loser re-reads the row as rotated and is correctly treated as reuse.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RefreshToken r WHERE r.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    /** Kills one device/login — used by logout and by reuse detection. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.familyId = :familyId AND r.revoked = false")
    int revokeFamily(@Param("familyId") UUID familyId);

    /** Kills every device of a user — used on deactivation. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.userId = :userId AND r.revoked = false")
    int revokeAllOfUser(@Param("userId") Long userId);

    /** Kills every *other* device of a user — used on an authenticated password change. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken r SET r.revoked = true
            WHERE r.userId = :userId AND r.familyId <> :keepFamilyId AND r.revoked = false""")
    int revokeAllOfUserExceptFamily(@Param("userId") Long userId, @Param("keepFamilyId") UUID keepFamilyId);

    /** Live families of a user, least-recently-used first — the eviction order for the device cap. */
    @Query("""
            SELECT r.familyId FROM RefreshToken r
            WHERE r.userId = :userId AND r.revoked = false AND r.expiresAt > :now
            GROUP BY r.familyId ORDER BY MAX(r.issuedAt) ASC""")
    List<UUID> activeFamiliesLeastRecentFirst(@Param("userId") Long userId, @Param("now") Instant now);

    /** Retention: rows whose usefulness has expired are removed by the nightly purge. */
    @Modifying
    @Query("DELETE FROM RefreshToken r WHERE r.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
