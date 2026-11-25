package com.aulara.organization.repository;

import com.aulara.organization.domain.entity.OrgActiveEnrollment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrgActiveEnrollmentRepository extends JpaRepository<OrgActiveEnrollment, Long> {

    Optional<OrgActiveEnrollment> findByOrganizationIdAndStudentIdAndCourseId(
            Long organizationId, Long studentId, Long courseId);

    /** Distinct active students for the org — the counting rule (students, not enrollments). */
    @Query("SELECT COUNT(DISTINCT e.studentId) FROM OrgActiveEnrollment e WHERE e.organizationId = :org")
    long countDistinctStudents(@Param("org") Long organizationId);
}
