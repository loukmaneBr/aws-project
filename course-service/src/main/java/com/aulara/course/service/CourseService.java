package com.aulara.course.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.course.domain.entity.Course;
import com.aulara.course.domain.entity.Group;
import com.aulara.course.domain.enums.CourseStatus;
import com.aulara.course.domain.enums.EnrollmentStatus;
import com.aulara.course.domain.enums.GroupStatus;
import com.aulara.course.dto.request.CourseRequest;
import com.aulara.course.dto.request.UpdateCourseRequest;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.mapper.CourseMapper;
import com.aulara.course.repository.BranchRefRepository;
import com.aulara.course.repository.CourseRepository;
import com.aulara.course.repository.EnrollmentRepository;
import com.aulara.course.repository.GroupRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CourseService {

    /** M7c: a generous safety ceiling on the active-courses listing (far above any real course count). */
    private static final int MAX_ACTIVE_COURSES = 1000;

    private final CourseRepository courses;
    private final GroupRepository groups;
    private final EnrollmentRepository enrollments;
    private final BranchRefRepository branches;
    private final TenantResolver tenant;

    public CourseService(CourseRepository courses, GroupRepository groups, EnrollmentRepository enrollments,
                         BranchRefRepository branches, TenantResolver tenant) {
        this.courses = courses;
        this.groups = groups;
        this.enrollments = enrollments;
        this.branches = branches;
        this.tenant = tenant;
    }

    @Transactional
    public CourseResponse create(CourseRequest request) {
        long orgId = tenant.orgId();
        Long branchId = validateBranch(orgId, request.branchId());
        Course course = new Course(orgId, request.name(), branchId);
        return toResponse(courses.save(course));
    }

    @Transactional
    public CourseResponse patch(Long id, UpdateCourseRequest request) {
        Course course = requireCourse(id);
        if (request.name() != null && !request.name().isBlank()) {
            course.rename(request.name().trim());
        }
        if (request.branchId() != null) {
            course.assignBranch(validateBranch(course.getOrganizationId(), request.branchId()));
        }
        return toResponse(course);
    }

    /**
     * Archive a course: it disappears from listings and refuses new enrollment, but the row and its
     * enrollment history are preserved. Courses are never hard-deleted (Phase 06 decision — resolves
     * the "delete course or enrolment" question: archive, don't delete).
     */
    @Transactional
    public CourseResponse archive(Long id) {
        Course course = requireCourse(id);
        course.archive();
        return toResponse(course);
    }

    @Transactional(readOnly = true)
    public CourseResponse get(Long id) {
        return toResponse(requireCourse(id));
    }

    @Transactional(readOnly = true)
    public List<CourseResponse> list() {
        // M7c: keep the List contract (the frontend consumes a plain array) but read a bounded page so the
        // listing can never be truly unbounded. The cap vastly exceeds any real tutoring centre's active
        // course count, so a branch-scoped caller never loses an in-branch course to the in-memory filter.
        return courses.findByOrganizationIdAndStatus(tenant.orgId(), CourseStatus.ACTIVE,
                        org.springframework.data.domain.PageRequest.of(0, MAX_ACTIVE_COURSES)).stream()
                .filter(c -> !CurrentUserContext.outOfBranchScope(c.getBranchId())) // Phase E: branch confinement
                .map(this::toResponse).toList();
    }

    /** A teacher's own courses — the distinct courses they run a group of (the "My courses" read). */
    @Transactional(readOnly = true)
    public List<CourseResponse> listByTeacher(Long teacherId) {
        long orgId = tenant.orgId();
        List<Long> courseIds = groups.findByOrganizationIdAndTeacherIdAndStatus(orgId, teacherId, GroupStatus.ACTIVE)
                .stream().map(Group::getCourseId).distinct().toList();
        return courseIds.stream()
                .map(id -> courses.findByIdAndOrganizationId(id, orgId).orElse(null))
                .filter(c -> c != null && c.getStatus() == CourseStatus.ACTIVE
                        && !CurrentUserContext.outOfBranchScope(c.getBranchId()))
                .map(this::toResponse).toList();
    }

    Course requireCourse(Long id) {
        Course course = courses.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Course", id));
        // Phase E: a branch-scoped caller cannot reach another branch's course — reads as not-found.
        if (CurrentUserContext.outOfBranchScope(course.getBranchId())) {
            throw new ResourceNotFoundException("Course", id);
        }
        return course;
    }

    private Long validateBranch(long orgId, Long branchId) {
        if (branchId == null) {
            return null; // org-wide course
        }
        branches.findByIdAndOrganizationId(branchId, orgId)
                .orElseThrow(() -> new BadRequestException("branch " + branchId
                        + " does not belong to this organization"));
        return branchId;
    }

    private CourseResponse toResponse(Course course) {
        return CourseMapper.toResponse(course,
                enrollments.countByCourseIdAndStatus(course.getId(), EnrollmentStatus.ACTIVE));
    }
}
