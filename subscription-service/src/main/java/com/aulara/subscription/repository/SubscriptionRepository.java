package com.aulara.subscription.repository;

import com.aulara.subscription.domain.entity.Subscription;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

/** All finders are organization-scoped (Phase 08). */
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    Optional<Subscription> findByIdAndOrganizationId(Long id, Long organizationId);

    Optional<Subscription> findFirstByOrganizationIdAndStudentIdOrderByCreatedAtDescIdDesc(
            Long organizationId, Long studentId);

    /** Phase B: a student's latest plan for a specific course (the consumer's course-aware deduction). */
    Optional<Subscription> findFirstByOrganizationIdAndStudentIdAndCourseIdOrderByCreatedAtDescIdDesc(
            Long organizationId, Long studentId, Long courseId);

    /** Phase B transition: a student's latest course-agnostic (legacy) plan, still covering any course. */
    Optional<Subscription> findFirstByOrganizationIdAndStudentIdAndCourseIdIsNullOrderByCreatedAtDescIdDesc(
            Long organizationId, Long studentId);

    /** Exclusivity is per (student, course): at most one live plan for a given course. */
    List<Subscription> findByOrganizationIdAndStudentIdAndCourseIdAndStatusNot(
            Long organizationId, Long studentId, Long courseId, SubscriptionStatus status);

    /** Phase C (D3): every plan of a roster's students on one course — the batch entitlement snapshot. */
    List<Subscription> findByOrganizationIdAndCourseIdAndStudentIdIn(
            Long organizationId, Long courseId, java.util.Collection<Long> studentIds);

    List<Subscription> findByOrganizationIdAndStudentIdAndStatusNot(
            Long organizationId, Long studentId, SubscriptionStatus status);

    List<Subscription> findByOrganizationIdAndStatusNot(Long organizationId, SubscriptionStatus status);

    List<Subscription> findByOrganizationIdAndStatus(Long organizationId, SubscriptionStatus status);

    long countByOrganizationIdAndStatus(Long organizationId, SubscriptionStatus status);

    Page<Subscription> findByOrganizationId(Long organizationId, Pageable pageable);

    /** Delta read (Phase 16): plans changed since the client's checkpoint, oldest change first. */
    Page<Subscription> findByOrganizationIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
            Long organizationId, java.time.LocalDateTime updatedAfter, Pageable pageable);

    Page<Subscription> findByOrganizationIdAndStatus(Long organizationId, SubscriptionStatus status, Pageable pageable);

    /** Distinct organizations with subscriptions — the nightly job chunks per org. */
    @Query("select distinct s.organizationId from Subscription s")
    List<Long> findDistinctOrganizationIds();
}
