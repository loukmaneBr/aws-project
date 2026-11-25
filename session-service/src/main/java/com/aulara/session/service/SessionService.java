package com.aulara.session.service;

import com.aulara.common.event.SessionCancelledEvent;
import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.common.event.SessionRescheduledEvent;
import com.aulara.common.event.TeacherSubstitutedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.client.dto.CourseDto;
import com.aulara.session.client.dto.GroupDto;
import com.aulara.session.domain.entity.Room;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.SessionStatus;
import com.aulara.session.dto.request.CreateSessionRequest;
import com.aulara.session.dto.request.RescheduleRequest;
import com.aulara.session.dto.response.SessionResponse;
import com.aulara.session.dto.response.TeacherLoadResponse;
import com.aulara.session.mapper.SessionMapper;
import com.aulara.session.messaging.SessionEventPublisher;
import com.aulara.session.repository.RoomRepository;
import com.aulara.session.repository.SessionRepository;
import com.aulara.session.repository.SessionSpecifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    private final SessionRepository sessions;
    private final DomainGateway domain;
    private final SessionEventPublisher publisher;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final ConflictService conflicts;
    private final RoomRepository rooms;
    private final AuditRecorder audit;
    private final TeacherAvailabilityService availability;

    public SessionService(SessionRepository sessions, DomainGateway domain, SessionEventPublisher publisher,
                          TenantResolver tenant, OrgTime orgTime, ConflictService conflicts, RoomRepository rooms,
                          AuditRecorder audit, TeacherAvailabilityService availability) {
        this.sessions = sessions;
        this.domain = domain;
        this.publisher = publisher;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.conflicts = conflicts;
        this.rooms = rooms;
        this.audit = audit;
        this.availability = availability;
    }

    // ------------------------------------------------------------- create

    @Transactional
    public SessionResponse create(CreateSessionRequest request) {
        long orgId = tenant.orgId();
        GroupDto group = domain.requireGroup(request.groupId());
        if (CurrentUserContext.outOfBranchScope(group.branchId())) {
            // Phase E: a branch-scoped caller (delegated MANAGE_SESSIONS) cannot schedule another branch's group.
            throw new ResourceNotFoundException("Group", request.groupId());
        }
        LocalDateTime end = request.endTime() != null ? request.endTime() : request.startTime().plusHours(1);
        if (!end.isAfter(request.startTime())) {
            throw new BadRequestException("endTime must be after startTime");
        }
        // Teacher and branch are auto-assigned from the group (spec §3 Sessions). The room is optional
        // and must sit in the session's branch. Then the conflict guard (Phase 21) refuses to double-book
        // the teacher or the room over an overlapping interval.
        Long roomId = validateRoom(orgId, request.roomId(), group.branchId());
        Long makeupForSessionId = validateMakeup(orgId, request.makeupForSessionId());
        conflicts.assertNoConflict(orgId, group.teacherId(), roomId, request.startTime(), end, null);
        availability.assertWithin(orgId, group.teacherId(), request.startTime(), end); // Phase L (opt-in)
        String courseName = safeCourseName(group.courseId());
        Session toCreate = new Session(orgId, group.courseId(), group.id(), group.teacherId(),
                request.startTime(), end, group.branchId(), roomId);
        if (makeupForSessionId != null) {
            toCreate.linkMakeup(makeupForSessionId);
        }
        Session session = sessions.save(toCreate);
        publisher.publishCreated(new SessionCreatedEvent(
                session.getId(), group.courseId(), courseName, group.teacherId(), session.getStartTime()));
        return SessionMapper.toResponse(session, courseName);
    }

    // -------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public SessionResponse get(Long id, CurrentUser caller) {
        Session session = require(id);
        assertVisible(session, caller);
        String courseName = safeCourseName(session.getCourseId());
        return SessionMapper.toResponse(session, courseName);
    }

    /** Role-scoped list (spec §2): admin all; teacher own; student self; parent own children's. */
    @Transactional(readOnly = true)
    public List<SessionResponse> list(String scope, SessionStatus status, Long courseId, CurrentUser caller,
                                     LocalDateTime updatedAfter) {
        long orgId = tenant.orgId();
        LocalDateTime startOfToday = orgTime.startOfToday(orgId);
        LocalDateTime startOfTomorrow = orgTime.startOfTomorrow(orgId);
        Specification<Session> spec = switch (caller.role()) {
            case OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF ->
                    SessionSpecifications.withFilters(orgId, scope, status, courseId, null, null,
                            startOfToday, startOfTomorrow);
            case TEACHER -> SessionSpecifications.withFilters(orgId, scope, status, courseId, caller.userId(), null,
                    startOfToday, startOfTomorrow);
            case STUDENT -> SessionSpecifications.withFilters(orgId, scope, status, courseId, null,
                    domain.groupIdsOfStudent(caller.userId()), startOfToday, startOfTomorrow);
            case PARENT -> SessionSpecifications.withFilters(orgId, scope, status, courseId, null,
                    groupIdsOfChildren(caller.userId()), startOfToday, startOfTomorrow);
        };
        if (updatedAfter != null) {
            // The caller's role scoping above is untouched: a delta read narrows what they already
            // see, it never widens it.
            spec = spec.and(SessionSpecifications.updatedAfter(updatedAfter));
        }
        // M7: push Phase E branch confinement into SQL so the row cap bounds the branch-correct set.
        // (The pre-M7 code capped at 500 first and filtered branches in memory after, so a scoped
        // caller could see far fewer rows than their branch actually holds.)
        Optional<Set<Long>> branchScope = CurrentUserContext.branchScope();
        if (branchScope.isPresent()) {
            spec = spec.and(SessionSpecifications.withinBranchScope(branchScope.get()));
        }
        // A delta read walks oldest-change-first so the client can advance its checkpoint safely.
        var sort = updatedAfter != null
                ? org.springframework.data.domain.Sort.by("updatedAt").ascending()
                : org.springframework.data.domain.Sort.by("startTime").ascending();
        // Hard cap: the only unbounded list in the system stays bounded (Step 17 pagination audit).
        return sessions.findAll(spec, org.springframework.data.domain.PageRequest.of(0, 500, sort))
                .getContent().stream()
                .map(SessionMapper::toResponse).toList();
    }

    private Set<Long> groupIdsOfChildren(Long parentUserId) {
        Set<Long> groupIds = new LinkedHashSet<>();
        for (Long childId : domain.childIdsOf(parentUserId)) {
            groupIds.addAll(domain.groupIdsOfStudent(childId));
        }
        return groupIds;
    }

    // ------------------------------------------------------ admin mutations

    @Transactional
    public SessionResponse cancel(Long id) {
        Session session = require(id);
        assertPlanned(session, "cancelled");
        session.cancel();
        CourseDto course = domain.requireCourse(session.getCourseId());
        publisher.publishCancelled(new SessionCancelledEvent(
                session.getId(), course.id(), course.name(), session.getStartTime(),
                domain.rosterRecipients(session.getGroupId(), session.getTeacherId())));
        return SessionMapper.toResponse(session, course.name());
    }

    /**
     * Substitute the teacher for one session (Phase 23, Scenario G). PLANNED-only; the substitute is
     * conflict-checked against their own sessions (reusing Phase 21); the original teacher is preserved
     * for audit and the effective teacher becomes the substitute. Everyone is told via TeacherSubstituted.
     */
    @Transactional
    public SessionResponse substitute(Long id, Long substituteTeacherId, Long byUserId) {
        long orgId = tenant.orgId();
        Session session = require(id);
        assertPlanned(session, "given a substitute");
        if (substituteTeacherId.equals(session.getTeacherId())) {
            throw new BadRequestException("Teacher " + substituteTeacherId + " already teaches this session");
        }
        Long original = session.getTeacherId();
        conflicts.assertNoConflict(orgId, substituteTeacherId, session.getRoomId(),
                session.getStartTime(), session.getEndTime(), session.getId());
        session.substitute(substituteTeacherId);

        CourseDto course = domain.requireCourse(session.getCourseId());
        Set<Long> recipients = new LinkedHashSet<>(domain.rosterRecipients(session.getGroupId(), null));
        recipients.add(original);
        recipients.add(substituteTeacherId);
        publisher.publishSubstituted(new TeacherSubstitutedEvent(session.getId(), course.id(), course.name(),
                original, substituteTeacherId, session.getStartTime(), List.copyOf(recipients)));
        audit.record("session.substituted", "Session", session.getId(),
                "teacher " + original + " -> " + substituteTeacherId + " on session " + session.getId(), null);
        log.info("session substituted: org={} session={} {} -> {} by user {}",
                orgId, session.getId(), original, substituteTeacherId, byUserId);
        return SessionMapper.toResponse(session, course.name());
    }

    @Transactional
    public SessionResponse reschedule(Long id, RescheduleRequest request) {
        Session old = require(id);
        assertPlanned(old, "rescheduled");
        LocalDateTime newEnd = request.newEndTime() != null ? request.newEndTime() : request.newStartTime().plusHours(1);
        if (!newEnd.isAfter(request.newStartTime())) {
            throw new BadRequestException("newEndTime must be after newStartTime");
        }
        // L7: a reschedule may not land in the past. This also guards the change-request approval path
        // (ChangeRequestService.approve replays a stored proposedStartTime through here), where a request
        // raised for a future slot could be approved after that slot has passed. Judged in the org's zone.
        if (request.newStartTime().isBefore(orgTime.now(old.getOrganizationId()))) {
            throw new BadRequestException("newStartTime cannot be in the past");
        }
        // The replacement keeps the original room unless a new one is named; either way it must sit in
        // the branch, and the new interval must not double-book the teacher or room — excluding the row
        // being superseded, so a session never conflicts with its own replacement.
        Long roomId = validateRoom(old.getOrganizationId(),
                request.newRoomId() != null ? request.newRoomId() : old.getRoomId(), old.getBranchId());
        conflicts.assertNoConflict(old.getOrganizationId(), old.getTeacherId(), roomId,
                request.newStartTime(), newEnd, old.getId());
        // Reschedule creates a NEW planned row; the old row is terminal and points at it (spec §4.1).
        Session replacement = sessions.save(new Session(old.getOrganizationId(), old.getCourseId(),
                old.getGroupId(), old.getTeacherId(), request.newStartTime(), newEnd, old.getBranchId(), roomId));
        old.markRescheduled(replacement.getId());

        CourseDto course = domain.requireCourse(old.getCourseId());
        publisher.publishRescheduled(new SessionRescheduledEvent(
                old.getId(), replacement.getId(), course.id(), course.name(),
                old.getStartTime(), replacement.getStartTime(),
                domain.rosterRecipients(old.getGroupId(), old.getTeacherId())));
        return SessionMapper.toResponse(replacement, course.name());
    }

    // -------------------------------------------------------------- stats

    @Transactional(readOnly = true)
    public long sessionsToday() {
        long orgId = tenant.orgId();
        return sessions.countByOrganizationIdAndStartTimeBetween(
                orgId, orgTime.startOfToday(orgId), orgTime.startOfTomorrow(orgId));
    }

    /** The teacher-profile quick stat (prototype §4.4): the caller's sessions in the current week. */
    @Transactional(readOnly = true)
    public long sessionsThisWeekOf(Long teacherId) {
        long orgId = tenant.orgId();
        LocalDateTime monday = orgTime.startOfWeek(orgId);
        return sessions.countByOrganizationIdAndTeacherIdAndStartTimeBetween(
                orgId, teacherId, monday, monday.plusDays(7));
    }

    /**
     * Teacher load across a window (Phase L): per teacher, how many sessions and how many minutes they
     * are scheduled for. Aggregated in-memory over the window (bounded), so no compensation logic — this
     * is a capacity view, not payroll.
     */
    @Transactional(readOnly = true)
    public List<TeacherLoadResponse> teacherLoad(LocalDateTime from, LocalDateTime to) {
        long orgId = tenant.orgId();
        Map<Long, long[]> byTeacher = new LinkedHashMap<>(); // teacherId -> [sessionCount, totalMinutes]
        for (Session session : sessions.findByOrganizationIdAndStartTimeBetween(orgId, from, to)) {
            long[] agg = byTeacher.computeIfAbsent(session.getTeacherId(), k -> new long[2]);
            agg[0]++;
            agg[1] += Duration.between(session.getStartTime(), session.getEndTime()).toMinutes();
        }
        return byTeacher.entrySet().stream()
                .map(e -> new TeacherLoadResponse(e.getKey(), e.getValue()[0], e.getValue()[1]))
                .toList();
    }

    // ------------------------------------------------------------ internal

    private Session require(Long id) {
        Session session = sessions.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Session", id));
        // Phase E: a branch-scoped caller cannot reach another branch's session — reads as not-found.
        if (CurrentUserContext.outOfBranchScope(session.getBranchId())) {
            throw new ResourceNotFoundException("Session", id);
        }
        return session;
    }

    private void assertPlanned(Session session, String action) {
        if (!session.isPlanned()) {
            throw new ConflictException("Session " + session.getId() + " is " + session.getStatus()
                    + " and cannot be " + action);
        }
    }

    /** Row-level visibility (spec §2/§5.11) for a single session. */
    private void assertVisible(Session session, CurrentUser caller) {
        boolean visible = switch (caller.role()) {
            case OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF -> true;
            case TEACHER -> session.getTeacherId().equals(caller.userId());
            case STUDENT -> domain.groupIdsOfStudent(caller.userId()).contains(session.getGroupId());
            case PARENT -> groupIdsOfChildren(caller.userId()).contains(session.getGroupId());
        };
        if (!visible) {
            throw new ForbiddenException("Not allowed to view session " + session.getId());
        }
    }

    private String safeCourseName(Long courseId) {
        try {
            return domain.requireCourse(courseId).name();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * Validates an optional room assignment (Phase 21): the room must exist in the org, be active, and
     * sit in the session's branch. A room on a branchless (org-wide) session is rejected — a room is a
     * branch fixture. Returns the room id unchanged, or {@code null} when none was requested.
     */
    private Long validateRoom(long orgId, Long roomId, Long sessionBranchId) {
        if (roomId == null) {
            return null;
        }
        Room room = rooms.findByIdAndOrganizationId(roomId, orgId)
                .orElseThrow(() -> new BadRequestException("Unknown room " + roomId));
        if (!room.isActive()) {
            throw new BadRequestException("Room " + roomId + " is inactive");
        }
        if (sessionBranchId == null) {
            throw new BadRequestException("A room requires the session to belong to a branch");
        }
        if (!room.getBranchId().equals(sessionBranchId)) {
            throw new BadRequestException("Room " + roomId + " is in branch " + room.getBranchId()
                    + ", not the session's branch " + sessionBranchId);
        }
        return roomId;
    }

    /**
     * Validates an optional make-up reference (Phase 23): it must point at a <b>CANCELLED</b> session in
     * the same org (the org scoping is the cross-tenant guard — a foreign id reads as "unknown").
     */
    private Long validateMakeup(long orgId, Long makeupForSessionId) {
        if (makeupForSessionId == null) {
            return null;
        }
        Session original = sessions.findByIdAndOrganizationId(makeupForSessionId, orgId)
                .orElseThrow(() -> new BadRequestException("Unknown make-up session " + makeupForSessionId));
        if (original.getStatus() != SessionStatus.CANCELLED) {
            throw new BadRequestException("A make-up must reference a CANCELLED session; session "
                    + makeupForSessionId + " is " + original.getStatus());
        }
        return makeupForSessionId;
    }
}
