package com.aulara.subscription.repository;

import com.aulara.subscription.domain.entity.RenewalRequest;
import com.aulara.subscription.domain.enums.RenewalStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RenewalRequestRepository extends JpaRepository<RenewalRequest, Long> {

    // subscription_id is globally unique, so this is inherently org-safe.
    boolean existsBySubscriptionIdAndStatus(Long subscriptionId, RenewalStatus status);

    // One pending first-plan ask per (student, course); renewals leave course_id null, so they never match.
    boolean existsByOrganizationIdAndCourseIdAndStudentIdAndStatus(
            Long organizationId, Long courseId, Long studentId, RenewalStatus status);

    Optional<RenewalRequest> findByIdAndOrganizationId(Long id, Long organizationId);

    List<RenewalRequest> findByOrganizationIdAndStatusOrderByCreatedAtAsc(Long organizationId, RenewalStatus status);

    List<RenewalRequest> findByOrganizationIdOrderByCreatedAtDesc(Long organizationId);
}
