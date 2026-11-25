package com.aulara.course.service;

import com.aulara.common.entitlement.EntitlementCache;
import com.aulara.common.event.EnrollmentActivatedEvent;
import com.aulara.common.event.EnrollmentEndedEvent;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.UpgradeRequiredException;
import com.aulara.course.client.SubscriptionGateway;
import com.aulara.course.client.UserGateway;
import com.aulara.course.messaging.EnrollmentEventPublisher;
import com.aulara.course.domain.entity.Enrollment;
import com.aulara.course.domain.entity.Group;
import com.aulara.course.domain.enums.EnrollmentStatus;
import com.aulara.course.domain.enums.EntitlementStatus;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.dto.response.RosterEntry;
import com.aulara.course.mapper.CourseMapper;
import com.aulara.course.repository.CourseRepository;
import com.aulara.course.repository.EnrollmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class EnrollmentService {

    private final EnrollmentRepository enrollments;
    private final CourseRepository courses;
    private final GroupService groupService;
    private final UserGateway users;
    private final SubscriptionGateway subscriptions;
    private final TenantResolver tenant;
    private final EntitlementCache entitlements;
    private final EnrollmentEventPublisher events;

    public EnrollmentService(EnrollmentRepository enrollments, CourseRepository courses,
                             GroupService groupService, UserGateway users, SubscriptionGateway subscriptions,
                             TenantResolver tenant, EntitlementCache entitlements,
                             EnrollmentEventPublisher events) {
        this.enrollments = enrollments;
        this.courses = courses;
        this.groupService = groupService;
        this.users = users;
        this.subscriptions = subscriptions;
        this.tenant = tenant;
        this.entitlements = entitlements;
        this.events = events;
    }

    // Groups and enrollments are never hard-deleted (Phase 06 decision): a group is ARCHIVED and an
    // enrollment is WITHDRAWN — history and past attendance are always preserved. No delete endpoint.

    /**
     * Enroll a student into a group — capacity is a hard ceiling on the group's ACTIVE enrollments. The
     * student thereby becomes entitled to the group's course; {@code courseId} is denormalized onto the
     * enrollment so the usage stream and entitlement reads stay course-based.
     */
    @Transactional
    public void enroll(Long groupId, Long studentId) {
        // Lock the group row so concurrent enrolments into the same group serialise: without it, two
        // enrollers can both read active = capacity-1 and both insert, exceeding the hard capacity ceiling.
        Group group = groupService.requireGroupForUpdate(groupId); // org/branch-scoped: cross-tenant -> 404
        if (group.isArchived()) {
            throw new ConflictException("Group " + groupId + " is archived and cannot accept enrollments");
        }
        // An archived course accepts no new students anywhere, including via a still-active group.
        courses.findByIdAndOrganizationId(group.getCourseId(), group.getOrganizationId())
                .filter(c -> !c.isArchived())
                .orElseThrow(() -> new ConflictException(
                        "Course " + group.getCourseId() + " is archived and cannot accept enrollments"));
        users.requireStudent(studentId);
        if (enrollments.existsByGroupIdAndStudentIdAndStatus(groupId, studentId, EnrollmentStatus.ACTIVE)) {
            throw new ConflictException("Student " + studentId + " is already enrolled in group " + groupId);
        }
        long active = enrollments.countByGroupIdAndStatus(groupId, EnrollmentStatus.ACTIVE);
        if (active >= group.getCapacity()) {
            throw new ConflictException("Group " + groupId + " is full (capacity " + group.getCapacity() + ")");
        }
        long orgId = group.getOrganizationId();
        assertWithinAllowance(orgId, studentId);

        enrollments.save(new Enrollment(orgId, group.getCourseId(), groupId, studentId));
        // Publish-in-path: usage is self-healing via reconciliation, so this rides no outbox.
        events.publishActivated(new EnrollmentActivatedEvent(orgId, studentId, group.getCourseId()));
    }

    /**
     * The growth gate (Phase 18): the plan's active-student allowance. It fires <em>only</em> for a
     * genuinely new student — one with no other ACTIVE enrollment in the org — because usage counts
     * distinct students, not enrollments. A student already active elsewhere never trips it, so a
     * family adding a second group is never blocked.
     *
     * <p><b>Fail-open</b>: if the allowance is unknown (cache cold, control plane unreachable) the
     * enrollment proceeds. Growth is never blocked by a billing outage — the worst outcome is a
     * deferred upsell. And the count this reads is course-service's own authoritative data, so a stale
     * allowance can only ever be too lenient, never wrongly restrictive.
     */
    private void assertWithinAllowance(long orgId, Long studentId) {
        boolean alreadyActive = enrollments.existsByOrganizationIdAndStudentIdAndStatus(
                orgId, studentId, EnrollmentStatus.ACTIVE);
        if (alreadyActive) {
            return; // not a new distinct student — usage is unchanged
        }
        entitlements.allowanceFor(orgId).ifPresent(allowance -> {
            long distinct = enrollments.countDistinctActiveStudents(orgId, EnrollmentStatus.ACTIVE);
            if (distinct >= allowance) {
                throw new UpgradeRequiredException(distinct, allowance);
            }
        });
    }

    @Transactional
    public void withdraw(Long groupId, Long studentId) {
        groupService.requireGroup(groupId);
        Enrollment enrollment = enrollments
                .findByGroupIdAndStudentIdAndStatus(groupId, studentId, EnrollmentStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Active enrollment for student " + studentId + " in group", groupId));
        enrollment.withdraw();
        events.publishEnded(new EnrollmentEndedEvent(
                enrollment.getOrganizationId(), studentId, enrollment.getCourseId()));
    }

    /**
     * The authoritative distinct active-student count for an org (Phase 18). Takes the org explicitly
     * rather than from the tenant context: organization-service's reconciliation calls this per org,
     * service-to-service, to heal its usage replica against the truth course-service owns.
     */
    @Transactional(readOnly = true)
    public long activeStudentCount(Long organizationId) {
        return enrollments.countDistinctActiveStudents(organizationId, EnrollmentStatus.ACTIVE);
    }

    /** Roster with display names, for the admin/teacher views and the attendance screen. */
    @Transactional(readOnly = true)
    public List<RosterEntry> roster(Long groupId) {
        return roster(groupId, null);
    }

    /** With a checkpoint, only the roster rows that changed since it (Phase 16). */
    @Transactional(readOnly = true)
    public List<RosterEntry> roster(Long groupId, java.time.LocalDateTime updatedAfter) {
        Group group = groupService.requireGroup(groupId);
        List<Enrollment> rows = updatedAfter == null
                ? enrollments.findByGroupIdAndStatus(groupId, EnrollmentStatus.ACTIVE)
                : enrollments.findByGroupIdAndStatusAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
                        groupId, EnrollmentStatus.ACTIVE, updatedAfter);
        // Phase C (D3): one batch call for the whole roster's entitlement badges; fail-open to UNKNOWN.
        List<Long> studentIds = rows.stream().map(Enrollment::getStudentId).toList();
        Map<Long, EntitlementStatus> badges = subscriptions.entitlements(group.getCourseId(), studentIds);
        // H2: one batch call for all student names instead of one per student; a name missing from the
        // map (never-resolved id) falls back to a placeholder rather than failing the whole roster.
        Map<Long, String> names = users.namesOf(studentIds);
        return rows.stream()
                .map(e -> new RosterEntry(e.getStudentId(),
                        names.getOrDefault(e.getStudentId(), "User #" + e.getStudentId()), e.getEnrolledAt(),
                        badges.getOrDefault(e.getStudentId(), EntitlementStatus.UNKNOWN)))
                .toList();
    }

    /** Bare ACTIVE student ids of a group — the internal contract session-service consumes. */
    @Transactional(readOnly = true)
    public List<Long> rosterIds(Long groupId) {
        groupService.requireGroup(groupId);
        return enrollments.findByGroupIdAndStatus(groupId, EnrollmentStatus.ACTIVE).stream()
                .map(Enrollment::getStudentId)
                .toList();
    }

    /** A student's ACTIVE course list (parent/student home screens). Distinct courses across their groups. */
    @Transactional(readOnly = true)
    public List<CourseResponse> coursesOfStudent(Long studentId) {
        long orgId = tenant.orgId();
        // L11: one batch load of the distinct courses instead of a findByIdAndOrganizationId per course
        // (the old SELECT-in-loop). Org-scope is re-checked in memory so a cross-tenant id can't leak.
        List<Long> courseIds = enrollments.findByStudentIdAndStatus(studentId, EnrollmentStatus.ACTIVE).stream()
                .map(Enrollment::getCourseId).distinct().toList();
        return courses.findAllById(courseIds).stream()
                .filter(c -> c.getOrganizationId() == orgId)
                .map(c -> CourseMapper.toResponse(c,
                        enrollments.countByCourseIdAndStatus(c.getId(), EnrollmentStatus.ACTIVE)))
                .toList();
    }

    /** Bare ACTIVE course ids of a student — internal contract for session-service scoping. */
    @Transactional(readOnly = true)
    public List<Long> courseIdsOfStudent(Long studentId) {
        return enrollments.findByStudentIdAndStatus(studentId, EnrollmentStatus.ACTIVE).stream()
                .map(Enrollment::getCourseId).distinct()
                .toList();
    }

    /** Bare ACTIVE group ids of a student — internal contract for session-service schedule scoping. */
    @Transactional(readOnly = true)
    public List<Long> groupIdsOfStudent(Long studentId) {
        return enrollments.findByStudentIdAndStatus(studentId, EnrollmentStatus.ACTIVE).stream()
                .map(Enrollment::getGroupId).distinct()
                .toList();
    }

    public boolean isGuardianOf(Long parentUserId, Long studentId) {
        return users.guardianIdsOf(studentId).contains(parentUserId);
    }
}
