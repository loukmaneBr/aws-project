package com.aulara.course.repository;

import com.aulara.course.domain.entity.Enrollment;
import com.aulara.course.domain.enums.EnrollmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EnrollmentRepository extends JpaRepository<Enrollment, Long> {

    /** ACTIVE count across all of a course's groups — the course-level enrolled total. */
    long countByCourseIdAndStatus(Long courseId, EnrollmentStatus status);

    // ---- group-scoped (a student enrols in a specific group) ----

    long countByGroupIdAndStatus(Long groupId, EnrollmentStatus status);

    boolean existsByGroupIdAndStudentIdAndStatus(Long groupId, Long studentId, EnrollmentStatus status);

    Optional<Enrollment> findByGroupIdAndStudentIdAndStatus(Long groupId, Long studentId, EnrollmentStatus status);

    List<Enrollment> findByGroupIdAndStatus(Long groupId, EnrollmentStatus status);

    /** Delta read (Phase 16): roster rows changed since the client's checkpoint. */
    List<Enrollment> findByGroupIdAndStatusAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
            Long groupId, EnrollmentStatus status, java.time.LocalDateTime updatedAfter);

    // ---- student-scoped (across all the student's groups) ----

    List<Enrollment> findByStudentIdAndStatus(Long studentId, EnrollmentStatus status);

    /** True when the student has any ACTIVE enrollment in the org — so they already count toward usage. */
    boolean existsByOrganizationIdAndStudentIdAndStatus(Long organizationId, Long studentId, EnrollmentStatus status);

    /**
     * The authoritative active-student count for the org (Phase 18): distinct students, not
     * enrollments — a student in three groups is one. course-service owns this number; the allowance
     * gate reads it directly, and organization-service's reconciliation trusts it over its own replica.
     */
    @org.springframework.data.jpa.repository.Query(
            "SELECT COUNT(DISTINCT e.studentId) FROM Enrollment e "
                    + "WHERE e.organizationId = :organizationId AND e.status = :status")
    long countDistinctActiveStudents(@org.springframework.data.repository.query.Param("organizationId") Long organizationId,
                                     @org.springframework.data.repository.query.Param("status") EnrollmentStatus status);
}
