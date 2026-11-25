package com.aulara.session.service;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.event.AttendanceCorrectedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.Role;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.domain.entity.AttendanceCorrection;
import com.aulara.session.domain.entity.AttendanceRecord;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.AttendanceStatus;
import com.aulara.session.dto.request.CorrectAttendanceRequest;
import com.aulara.session.messaging.SessionEventPublisher;
import com.aulara.session.repository.AttendanceCorrectionRepository;
import com.aulara.session.repository.AttendanceRecordRepository;
import com.aulara.session.repository.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded, audited attendance corrections (Phase 15).
 *
 * <p>Three rules define the feature. Corrections are <b>append-only</b> — the original mark is never
 * overwritten, and the effective status is derived (latest correction wins), so the trail always shows
 * what was first recorded. They are <b>bounded</b> — allowed only within a window after the session
 * ended, measured at the organization's own clock. And they are <b>role-gated</b> — the teacher's
 * post-submit lock stays firmly in place; a teacher who needs a change routes through the existing
 * change-request channel, which an admin decides.
 *
 * <p>The pack delta lives in subscription-service: this service states the fact, the money service
 * decides what it costs.
 */
@Service
public class AttendanceCorrectionService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceCorrectionService.class);

    private final SessionRepository sessions;
    private final AttendanceRecordRepository records;
    private final AttendanceCorrectionRepository corrections;
    private final DomainGateway domain;
    private final SessionEventPublisher publisher;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final AuditRecorder audit;
    private final int windowDays;

    public AttendanceCorrectionService(SessionRepository sessions, AttendanceRecordRepository records,
                                       AttendanceCorrectionRepository corrections, DomainGateway domain,
                                       SessionEventPublisher publisher, TenantResolver tenant, OrgTime orgTime,
                                       AuditRecorder audit,
                                       @Value("${aulara.attendance.correction-window-days:7}") int windowDays) {
        this.sessions = sessions;
        this.records = records;
        this.corrections = corrections;
        this.domain = domain;
        this.publisher = publisher;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.audit = audit;
        this.windowDays = windowDays;
    }

    /** Roles that may correct a finalized record (BUILD_PLAN_V3 Phase 15). Teachers deliberately excluded. */
    private static boolean mayCorrect(Role role) {
        return role == Role.OWNER || role == Role.ORG_ADMIN || role == Role.STAFF;
    }

    @Transactional
    public AttendanceCorrection correct(Long sessionId, CorrectAttendanceRequest request, CurrentUser caller) {
        long orgId = tenant.orgId();
        if (!mayCorrect(caller.role())) {
            throw new ForbiddenException(caller.role() == Role.TEACHER
                    ? "Teachers cannot correct submitted attendance; raise a change request instead"
                    : "Not allowed to correct attendance");
        }

        // Replay of the same correction id returns the original outcome — never a second pack delta.
        var existing = corrections.findByOrganizationIdAndCorrectionId(orgId, request.correctionId());
        if (existing.isPresent()) {
            return existing.get();
        }

        Session session = sessions.findByIdAndOrganizationId(sessionId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Session", sessionId));
        assertWithinWindow(session, orgId);

        AttendanceRecord record = records.findBySessionIdAndStudentId(sessionId, request.studentId())
                .orElseThrow(() -> new BadRequestException(
                        "Student " + request.studentId() + " has no attendance record for this session"));

        AttendanceStatus effective = effectiveStatusOf(orgId, sessionId, request.studentId(), record.getStatus());
        if (effective == request.newStatus()) {
            throw new ConflictException("Attendance is already " + request.newStatus() + " for this student");
        }

        AttendanceCorrection correction = corrections.save(new AttendanceCorrection(
                request.correctionId(), orgId, sessionId, request.studentId(),
                effective, request.newStatus(), request.reason(), caller.userId()));

        // Phase 15's correction trail generalizes into the uniform audit table (dual-written here).
        audit.record("attendance.corrected", "Attendance", request.correctionId(),
                "student " + request.studentId() + " on session " + sessionId + ": "
                        + effective + " -> " + request.newStatus(), request.reason());

        // Observability signal the council asked for: correction volume is an ops smell when it rises.
        log.info("attendance corrected: org={} session={} student={} {} -> {} by user {} (correction {})",
                orgId, sessionId, request.studentId(), effective, request.newStatus(),
                caller.userId(), request.correctionId());

        publisher.publishAttendanceCorrected(new AttendanceCorrectedEvent(
                request.correctionId(), sessionId, request.studentId(),
                effective != null ? effective.name() : null, request.newStatus().name(),
                caller.userId(), safeRecipients(request.studentId())));
        return correction;
    }

    /**
     * The window closes {@code windowDays} after the session ended, at the organization's own clock —
     * "7 days" must mean 7 days at the centre, not at whichever host happens to run the service.
     */
    private void assertWithinWindow(Session session, long orgId) {
        var deadline = session.getEndTime().plusDays(windowDays);
        if (orgTime.now(orgId).isAfter(deadline)) {
            throw new ConflictException("correction_window_closed: attendance for this session could only be "
                    + "corrected until " + deadline + " (" + windowDays + " days after it ended)");
        }
    }

    // ------------------------------------------------------- effective status (shared with reads)

    /** The status in force for one student: the latest correction if any, else the original mark. */
    @Transactional(readOnly = true)
    public AttendanceStatus effectiveStatusOf(long orgId, Long sessionId, Long studentId, AttendanceStatus original) {
        return corrections.findByOrganizationIdAndSessionIdAndStudentIdOrderByIdDesc(orgId, sessionId, studentId)
                .stream().findFirst()
                .map(AttendanceCorrection::getNewStatus)
                .orElse(original);
    }

    /**
     * Effective statuses for a whole session, keyed by student. The repository returns newest-first, so
     * the first correction seen for a student is the one in force.
     */
    @Transactional(readOnly = true)
    public Map<Long, AttendanceStatus> effectiveBySessionStudent(long orgId, Long sessionId) {
        Map<Long, AttendanceStatus> latest = new HashMap<>();
        for (AttendanceCorrection correction : corrections.findByOrganizationIdAndSessionIdOrderByIdDesc(orgId, sessionId)) {
            latest.putIfAbsent(correction.getStudentId(), correction.getNewStatus());
        }
        return latest;
    }

    /** Effective statuses across all of a student's sessions, keyed by session — for history and rates. */
    @Transactional(readOnly = true)
    public Map<Long, AttendanceStatus> effectiveByStudentSession(long orgId, Long studentId) {
        Map<Long, AttendanceStatus> latest = new HashMap<>();
        for (AttendanceCorrection correction : corrections.findByOrganizationIdAndStudentIdOrderByIdDesc(orgId, studentId)) {
            latest.putIfAbsent(correction.getSessionId(), correction.getNewStatus());
        }
        return latest;
    }

    private List<Long> safeRecipients(Long studentId) {
        try {
            return domain.recipientsOf(studentId);
        } catch (RuntimeException ex) {
            return List.of(studentId);
        }
    }
}
