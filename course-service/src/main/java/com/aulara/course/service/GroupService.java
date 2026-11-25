package com.aulara.course.service;

import com.aulara.common.event.EnrollmentEndedEvent;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.course.client.UserGateway;
import com.aulara.course.domain.entity.Course;
import com.aulara.course.domain.entity.Enrollment;
import com.aulara.course.domain.entity.Group;
import com.aulara.course.domain.enums.EnrollmentStatus;
import com.aulara.course.domain.enums.GroupStatus;
import com.aulara.course.dto.request.GroupRequest;
import com.aulara.course.dto.request.UpdateGroupRequest;
import com.aulara.course.dto.response.GroupResponse;
import com.aulara.course.mapper.CourseMapper;
import com.aulara.course.messaging.EnrollmentEventPublisher;
import com.aulara.course.repository.EnrollmentRepository;
import com.aulara.course.repository.GroupRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Groups of a course — each a scheduled cohort with its own teacher and capacity. The course is validated
 * and org-scoped through {@link CourseService}; the group's branch is denormalized from that course.
 */
@Service
public class GroupService {

    private final GroupRepository groups;
    private final CourseService courseService;
    private final EnrollmentRepository enrollments;
    private final UserGateway users;
    private final TenantResolver tenant;
    private final EnrollmentEventPublisher events;

    public GroupService(GroupRepository groups, CourseService courseService, EnrollmentRepository enrollments,
                        UserGateway users, TenantResolver tenant, EnrollmentEventPublisher events) {
        this.groups = groups;
        this.courseService = courseService;
        this.enrollments = enrollments;
        this.users = users;
        this.tenant = tenant;
        this.events = events;
    }

    @Transactional
    public GroupResponse create(Long courseId, GroupRequest request) {
        Course course = courseService.requireCourse(courseId); // org- and branch-scoped
        if (course.isArchived()) {
            throw new ConflictException("Course " + courseId + " is archived and cannot accept new groups");
        }
        users.requireTeacher(request.teacherId());
        Group group = new Group(course.getOrganizationId(), courseId, request.name(), request.teacherId(),
                request.capacity(), course.getBranchId());
        return toResponse(groups.save(group));
    }

    @Transactional
    public GroupResponse patch(Long id, UpdateGroupRequest request) {
        Group group = requireGroup(id);
        if (request.teacherId() != null && !request.teacherId().equals(group.getTeacherId())) {
            users.requireTeacher(request.teacherId());
            group.assignTeacher(request.teacherId());
        }
        if (request.name() != null && !request.name().isBlank()) {
            group.rename(request.name().trim());
        }
        if (request.capacity() != null) {
            // Capacity is a hard ceiling on ACTIVE enrolments; it may not be lowered below the current roster,
            // which would permanently break the active <= capacity invariant (and read as "full" to enrol).
            long active = enrollments.countByGroupIdAndStatus(group.getId(), EnrollmentStatus.ACTIVE);
            if (request.capacity() < active) {
                throw new ConflictException("Capacity " + request.capacity() + " is below the group's "
                        + active + " active enrolment(s)");
            }
            group.changeCapacity(request.capacity());
        }
        return toResponse(group);
    }

    /** Archive a group: hidden from listings, refuses new enrollment; roster history preserved. */
    @Transactional
    public GroupResponse archive(Long id) {
        Group group = requireGroup(id);
        group.archive();
        // M11: archiving a group ends its ACTIVE enrollments too. Otherwise they stay ACTIVE forever —
        // still counting toward the plan allowance/usage, keeping students "entitled" to the course and
        // on rosters, with no group to attend. Each withdrawal emits EnrollmentEnded exactly like an
        // explicit withdraw, so subscription-entitlement and the org usage mirror reconcile. Enrollments
        // are never hard-deleted (Phase 06) — WITHDRAWN preserves history/attendance.
        for (Enrollment enrollment : enrollments.findByGroupIdAndStatus(group.getId(), EnrollmentStatus.ACTIVE)) {
            enrollment.withdraw();
            events.publishEnded(new EnrollmentEndedEvent(
                    enrollment.getOrganizationId(), enrollment.getStudentId(), enrollment.getCourseId()));
        }
        return toResponse(group);
    }

    @Transactional(readOnly = true)
    public GroupResponse get(Long id) {
        return toResponse(requireGroup(id));
    }

    @Transactional(readOnly = true)
    public List<GroupResponse> listByCourse(Long courseId) {
        courseService.requireCourse(courseId);
        return groups.findByOrganizationIdAndCourseIdAndStatus(tenant.orgId(), courseId, GroupStatus.ACTIVE)
                .stream().map(this::toResponse).toList();
    }

    /** Org-scoped resolve with branch confinement — a cross-tenant/out-of-branch id reads as not-found. */
    public Group requireGroup(Long id) {
        Group group = groups.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Group", id));
        if (CurrentUserContext.outOfBranchScope(group.getBranchId())) {
            throw new ResourceNotFoundException("Group", id);
        }
        return group;
    }

    /**
     * As {@link #requireGroup}, but takes a pessimistic write lock on the group row. Used by the enrol path so
     * the capacity check-then-insert serialises against concurrent enrolments into the same group. Call only
     * inside a transaction.
     */
    public Group requireGroupForUpdate(Long id) {
        Group group = groups.findByIdAndOrganizationIdForUpdate(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Group", id));
        if (CurrentUserContext.outOfBranchScope(group.getBranchId())) {
            throw new ResourceNotFoundException("Group", id);
        }
        return group;
    }

    private GroupResponse toResponse(Group group) {
        return CourseMapper.toResponse(group,
                enrollments.countByGroupIdAndStatus(group.getId(), EnrollmentStatus.ACTIVE));
    }
}
