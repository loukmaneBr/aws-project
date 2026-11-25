package com.aulara.course.repository;

import com.aulara.course.domain.entity.Course;
import com.aulara.course.domain.enums.CourseStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** All finders are organization-scoped (Phase 06): a course id resolves only within its tenant. */
public interface CourseRepository extends JpaRepository<Course, Long> {

    Optional<Course> findByIdAndOrganizationId(Long id, Long organizationId);

    List<Course> findByOrganizationIdAndStatus(Long organizationId, CourseStatus status);

    /** M7c: a bounded variant so the courses listing can never return an unbounded result set. */
    List<Course> findByOrganizationIdAndStatus(Long organizationId, CourseStatus status, Pageable pageable);
}
