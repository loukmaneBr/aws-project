package com.aulara.course.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.course.dto.request.EnrollRequest;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.dto.response.RosterEntry;
import com.aulara.course.service.EnrollmentService;
import com.aulara.course.service.GroupService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class EnrollmentController {

    private final EnrollmentService enrollments;
    private final GroupService groups;
    private final CapabilityGuard capabilityGuard;

    public EnrollmentController(EnrollmentService enrollments, GroupService groups,
                                CapabilityGuard capabilityGuard) {
        this.enrollments = enrollments;
        this.groups = groups;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping("/groups/{groupId}/enrollments")
    public ResponseEntity<Void> enroll(@PathVariable Long groupId, @Valid @RequestBody EnrollRequest request) {
        capabilityGuard.require(Capability.MANAGE_ENROLLMENTS);
        enrollments.enroll(groupId, request.studentId());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @DeleteMapping("/groups/{groupId}/enrollments/{studentId}")
    public ResponseEntity<Void> withdraw(@PathVariable Long groupId, @PathVariable Long studentId) {
        capabilityGuard.require(Capability.MANAGE_ENROLLMENTS);
        enrollments.withdraw(groupId, studentId);
        return ResponseEntity.noContent().build();
    }

    /** Roster with names — ADMIN or the group's own teacher (spec §2). */
    @GetMapping("/groups/{groupId}/roster")
    public List<RosterEntry> roster(@PathVariable Long groupId,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false)
                                    @org.springframework.format.annotation.DateTimeFormat(
                                            iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                                    java.time.LocalDateTime updatedAfter) {
        CurrentUser me = CurrentUserContext.require();
        if (!me.role().isAdminLevel()) {
            if (me.role() != Role.TEACHER
                    || !groups.get(groupId).teacherId().equals(me.userId())) {
                throw new ForbiddenException("Only an admin or the group's teacher may view the roster");
            }
        }
        return enrollments.roster(groupId, updatedAfter);
    }

    /**
     * Bare ACTIVE student ids of a group. Internal contract for session-service (service-to-service calls
     * bypass the gateway, so no identity is demanded — same trust model as user-service lookups).
     */
    @GetMapping("/groups/{groupId}/roster-ids")
    public List<Long> rosterIds(@PathVariable Long groupId) {
        rejectEndUsers();
        return enrollments.rosterIds(groupId);
    }

    /**
     * Bare ACTIVE course ids of a student. Internal contract for session-service (headerless,
     * service-to-service — same trust model as roster-ids).
     */
    @GetMapping("/students/{studentId}/course-ids")
    public List<Long> courseIdsOfStudent(@PathVariable Long studentId) {
        rejectEndUsers();
        return enrollments.courseIdsOfStudent(studentId);
    }

    /**
     * Bare ACTIVE group ids of a student. Internal contract for session-service schedule scoping
     * (headerless, service-to-service).
     */
    @GetMapping("/students/{studentId}/group-ids")
    public List<Long> groupIdsOfStudent(@PathVariable Long studentId) {
        rejectEndUsers();
        return enrollments.groupIdsOfStudent(studentId);
    }

    /**
     * These are service-to-service contracts (session-service, headerless). The gateway routes /api/groups and
     * /api/students to this service, so an end user could otherwise enumerate who is enrolled where; a request that
     * carries an end-user identity (which the gateway always injects) is refused. Same dual-audience rule as the
     * user-service lookups.
     */
    private static void rejectEndUsers() {
        if (CurrentUserContext.get() != null) {
            throw new ForbiddenException("This endpoint is for internal services only");
        }
    }

    /** A student's active courses — the student themselves, one of their guardians, or an admin. */
    @GetMapping("/students/{studentId}/courses")
    public List<CourseResponse> coursesOfStudent(@PathVariable Long studentId) {
        CurrentUser me = CurrentUserContext.require();
        boolean allowed = switch (me.role()) {
            case OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF -> true;
            case STUDENT -> me.userId().equals(studentId);
            case PARENT -> enrollments.isGuardianOf(me.userId(), studentId);
            default -> false;
        };
        if (!allowed) {
            throw new ForbiddenException("Not allowed to view courses of student " + studentId);
        }
        return enrollments.coursesOfStudent(studentId);
    }
}
