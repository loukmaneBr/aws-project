package com.aulara.session.service;

import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.SessionStatus;
import com.aulara.session.exception.ScheduleConflictException;
import com.aulara.session.repository.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Blocks double-bookings (Phase 21): the same teacher, or the same room, cannot occupy two overlapping
 * intervals within an organization. Overlap is strict ({@code start < other.end AND other.start < end}),
 * so back-to-back sessions that merely touch endpoints are fine. A cancelled or superseded
 * (rescheduled) session frees its slot and is excluded from the conflict set.
 *
 * <p>All the times involved are the organization's own local datetimes (Phase 07), so comparing them
 * directly is the org-zone interval math — no cross-zone conversion within one org.
 */
@Service
public class ConflictService {

    private static final Logger log = LoggerFactory.getLogger(ConflictService.class);

    /** A session occupies its teacher/room unless it was cancelled or superseded by a reschedule. */
    private static final Set<SessionStatus> OCCUPYING = EnumSet.of(SessionStatus.PLANNED, SessionStatus.COMPLETED);

    private final SessionRepository sessions;
    private final OrgTime orgTime;

    public ConflictService(SessionRepository sessions, OrgTime orgTime) {
        this.sessions = sessions;
        this.orgTime = orgTime;
    }

    /**
     * Refuses the booking if it would double-book the teacher or the room. {@code excludeSessionId} is
     * the session being rescheduled (so it never conflicts with its own replacement); pass {@code null}
     * on create.
     *
     * <p>Only sessions that have not yet ended count: a class already over no longer holds its room or
     * teacher, and a future booking can never overlap a past interval anyway. "Ended" is measured at the
     * organization's own clock (Phase 07).
     */
    public void assertNoConflict(long orgId, Long teacherId, Long roomId,
                                 LocalDateTime start, LocalDateTime end, Long excludeSessionId) {
        detect(orgId, teacherId, roomId, start, end, excludeSessionId).ifPresent(conflict -> {
            throw conflict;
        });
    }

    /**
     * Non-throwing conflict check (Phase 22): returns the first conflict as a ready-to-throw exception,
     * or empty if the slot is free. The generator uses this to mark an occurrence CONFLICT and move on,
     * rather than aborting the run; the manual mutation paths turn it into a thrown 409.
     */
    public Optional<ScheduleConflictException> detect(long orgId, Long teacherId, Long roomId,
                                                      LocalDateTime start, LocalDateTime end, Long excludeSessionId) {
        LocalDateTime now = orgTime.now(orgId);
        List<Session> teacherClashes =
                sessions.overlappingForTeacher(orgId, teacherId, OCCUPYING, now, start, end, excludeSessionId);
        if (!teacherClashes.isEmpty()) {
            return Optional.of(conflict(ScheduleConflictException.Resource.TEACHER, teacherId, orgId,
                    teacherClashes.get(0)));
        }
        if (roomId != null) {
            List<Session> roomClashes =
                    sessions.overlappingForRoom(orgId, roomId, OCCUPYING, now, start, end, excludeSessionId);
            if (!roomClashes.isEmpty()) {
                return Optional.of(conflict(ScheduleConflictException.Resource.ROOM, roomId, orgId,
                        roomClashes.get(0)));
            }
        }
        return Optional.empty();
    }

    private ScheduleConflictException conflict(ScheduleConflictException.Resource resource, Long resourceId,
                                              long orgId, Session blocker) {
        // Conflict-rejection signal (a scheduling-pressure metric the council asked for).
        log.info("schedule conflict: org={} {}={} blocked by session {} ({}–{})",
                orgId, resource.name().toLowerCase(), resourceId, blocker.getId(),
                blocker.getStartTime(), blocker.getEndTime());
        return new ScheduleConflictException(resource, resourceId, blocker.getId(),
                blocker.getStartTime(), blocker.getEndTime());
    }
}
