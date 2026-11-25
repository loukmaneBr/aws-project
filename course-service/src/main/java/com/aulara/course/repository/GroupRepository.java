package com.aulara.course.repository;

import com.aulara.course.domain.entity.Group;
import com.aulara.course.domain.enums.GroupStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** All finders are organization-scoped: a group id resolves only within its tenant. */
public interface GroupRepository extends JpaRepository<Group, Long> {

    Optional<Group> findByIdAndOrganizationId(Long id, Long organizationId);

    /**
     * Same org-scoped lookup, but takes a pessimistic write lock on the group row so concurrent enrolments
     * into the same group serialise: the capacity check-then-insert in {@code EnrollmentService.enroll} is
     * race-free because the second enroller waits on this row until the first has committed its enrolment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Group g where g.id = :id and g.organizationId = :organizationId")
    Optional<Group> findByIdAndOrganizationIdForUpdate(@Param("id") Long id, @Param("organizationId") Long organizationId);

    List<Group> findByOrganizationIdAndStatus(Long organizationId, GroupStatus status);

    List<Group> findByOrganizationIdAndCourseIdAndStatus(Long organizationId, Long courseId, GroupStatus status);

    List<Group> findByOrganizationIdAndTeacherIdAndStatus(Long organizationId, Long teacherId, GroupStatus status);
}
