package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.Organization;
import com.aulara.organization.domain.enums.OrganizationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrganizationRepository extends JpaRepository<Organization, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<Organization> {

    boolean existsBySlug(String slug);

    /** How many schools sit in each lifecycle status (platform dashboard). */
    @Query("select o.status, count(o) from Organization o group by o.status")
    List<Object[]> countGroupedByStatus();

    long countBySignupReview(com.aulara.organization.domain.enums.SignupReview review);

    long countByStatusAndSignupReview(OrganizationStatus status, com.aulara.organization.domain.enums.SignupReview review);

    /** Schools whose owner asked to leave and that the platform has not archived yet. */
    @Query("select count(o) from Organization o where o.offboardRequestedAt is not null and o.archivedAt is null")
    long countOffboardingRequests();

    List<Organization> findBySignupReviewOrderByCreatedAtAsc(com.aulara.organization.domain.enums.SignupReview review);

    List<Organization> findByStatusAndSignupReviewOrderByCreatedAtAsc(
            OrganizationStatus status, com.aulara.organization.domain.enums.SignupReview review);

    Optional<Organization> findBySlug(String slug);

    List<Organization> findByStatus(OrganizationStatus status);

    /** Never-activated shells for the purge job (Phase 25). */
    List<Organization> findByStatusAndCreatedAtBefore(OrganizationStatus status, LocalDateTime cutoff);

    /** ARCHIVED orgs whose retention window has elapsed — the offboarding purge job (Phase 26). */
    List<Organization> findByStatusAndArchivedAtBefore(OrganizationStatus status, LocalDateTime cutoff);

    /**
     * Public directory search (V11). Returns only opted-in ({@code publicListed}) centres in a listable
     * status, narrowed by a free-text query (name or city) and a city filter. Both patterns are supplied
     * already lowercased and pre-wrapped by the caller — an absent filter is the match-all {@code "%"} —
     * so there are no nullable bind parameters to confuse the database's type inference; the nullable city
     * column is coalesced to the empty string so a null never falls out of a {@code LIKE}. Reads only the
     * non-RLS registry table.
     */
    @Query("""
            SELECT o FROM Organization o
            WHERE o.publicListed = true AND o.directoryBlocked = false AND o.status IN :statuses
              AND (LOWER(o.name) LIKE :q OR LOWER(COALESCE(o.publicCity, '')) LIKE :q)
              AND LOWER(COALESCE(o.publicCity, '')) LIKE :city
            """)
    Page<Organization> searchPublic(@Param("q") String q, @Param("city") String city,
                                    @Param("statuses") Collection<OrganizationStatus> statuses, Pageable pageable);

    /** One listed centre by slug for the public profile — private/non-listable slugs return empty (→ 404). */
    Optional<Organization> findBySlugAndPublicListedIsTrueAndDirectoryBlockedIsFalseAndStatusIn(
            String slug, Collection<OrganizationStatus> statuses);
}
