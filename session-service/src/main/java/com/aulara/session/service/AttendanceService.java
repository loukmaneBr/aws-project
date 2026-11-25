package com.aulara.session.service;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.WriteRejectedException;
import com.aulara.common.error.WriteRejectionCode;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.idempotency.ClientOperationStore;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.session.client.DomainGateway;
import com.aulara.session.client.dto.SubscriptionDto;
import com.aulara.session.domain.entity.AttendanceRecord;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.AttendanceStatus;
import com.aulara.session.dto.request.MarkAttendanceRequest;
import com.aulara.session.dto.response.AttendanceSummary;
import com.aulara.session.dto.response.AttendanceView;
import com.aulara.session.messaging.SessionEventPublisher;
import com.aulara.session.repository.AttendanceRecordRepository;
import com.aulara.session.repository.SessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AttendanceService {

    private static final String SUBMIT_ENDPOINT = "POST /api/sessions/{id}/attendance/submit";

    private final SessionRepository sessions;
    private final AttendanceRecordRepository records;
    private final DomainGateway domain;
    private final SessionEventPublisher publisher;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final ClientOperationStore clientOps;
    private final AttendanceCorrectionService corrections;
    private final CapabilityGuard capabilityGuard;
    private final int replayWindowDays;
    /** D2 (Phase C): true blocks a mark without a live plan; false (default) allows it and flags downstream. */
    private final boolean enforceEntitlement;

    public AttendanceService(SessionRepository sessions, AttendanceRecordRepository records,
                             DomainGateway domain, SessionEventPublisher publisher, TenantResolver tenant,
                             OrgTime orgTime,
                             ClientOperationStore clientOps, AttendanceCorrectionService corrections,
                             CapabilityGuard capabilityGuard,
                             @org.springframework.beans.factory.annotation.Value(
                                     "${aulara.attendance.correction-window-days:7}") int replayWindowDays,
                             @org.springframework.beans.factory.annotation.Value(
                                     "${aulara.attendance.enforce-entitlement:false}") boolean enforceEntitlement) {
        this.sessions = sessions;
        this.records = records;
        this.domain = domain;
        this.publisher = publisher;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.clientOps = clientOps;
        this.corrections = corrections;
        this.capabilityGuard = capabilityGuard;
        this.replayWindowDays = replayWindowDays;
        this.enforceEntitlement = enforceEntitlement;
    }

    // ------------------------------------------------------------- read

    @Transactional(readOnly = true)
    public AttendanceView view(Long sessionId, CurrentUser caller) {
        Session session = requireOwnedSession(sessionId, caller, true); // admin may view
        List<Long> roster = domain.rosterIds(session.getGroupId());
        Map<Long, AttendanceStatus> marks = new HashMap<>();
        for (AttendanceRecord record : records.findBySessionId(sessionId)) {
            marks.put(record.getStudentId(), record.getStatus());
        }
        // Corrections (Phase 15) override the original mark — reads always show the effective status.
        marks.putAll(corrections.effectiveBySessionStudent(tenant.orgId(), sessionId));
        // H2: one batch call for all roster names instead of one per student; a missing name falls back to a placeholder.
        Map<Long, String> names = domain.namesOf(roster);
        List<AttendanceView.Entry> entries = roster.stream()
                .map(studentId -> new AttendanceView.Entry(studentId,
                        names.getOrDefault(studentId, "Student #" + studentId), marks.get(studentId)))
                .toList();
        int marked = (int) entries.stream().filter(e -> e.status() != null).count();
        return new AttendanceView(sessionId, session.getStatus(), entries.size(), marked, entries);
    }

    // ------------------------------------------------------------- mark

    /**
     * Bulk upsert of marks. Only while the session is PLANNED and not before its start time; every
     * marked student must be on the roster and hold a live subscription (spec §5.4/§5.5, blueprint
     * §8.3). Partial arrays are allowed.
     */
    @Transactional
    public AttendanceView mark(Long sessionId, MarkAttendanceRequest request, CurrentUser caller) {
        Session session = requireOwnedSession(sessionId, caller, false); // teacher only
        if (!session.isPlanned()) {
            throw new ConflictException("Session " + sessionId + " is " + session.getStatus()
                    + "; attendance is read-only");
        }
        // The attendance window is judged on the SCHOOL's wall clock, not the server's UTC. Session times are
        // stored in the organization's local zone (the same OrgTime the scheduler uses for day windows), so
        // comparing them against a server clock in another zone wrongly blocks (or admits) marking in a
        // session's first hour. All three window checks below use this single org-clock "now".
        LocalDateTime now = orgTime.now(tenant.orgId());
        if (now.isBefore(session.getStartTime())) {
            throw new BadRequestException("Attendance cannot be recorded before the session starts");
        }
        Set<Long> roster = new LinkedHashSet<>(domain.rosterIds(session.getGroupId()));

        for (MarkAttendanceRequest.Mark m : request.marks()) {
            if (!roster.contains(m.studentId())) {
                throw new BadRequestException("Student " + m.studentId() + " is not enrolled in this session's group");
            }
            if (m.occurredAt() != null && m.occurredAt().isAfter(now)) {
                throw new BadRequestException("occurredAt cannot be in the future"); // WriteRejectionCode.OCCURRED_AT_INVALID
            }
            // Long-offline policy (Phase 16): a queued mark older than the correction window is past
            // the point where the system is willing to rewrite the past silently. It is refused with
            // op_expired so the client parks it for staff review rather than retrying forever — the
            // same boundary corrections respect, so the two paths cannot disagree.
            if (m.occurredAt() != null && m.occurredAt().isBefore(now.minusDays(replayWindowDays))) {
                throw new WriteRejectedException(WriteRejectionCode.OP_EXPIRED,
                        "This attendance was recorded more than " + replayWindowDays
                                + " days ago and can no longer be submitted; ask staff to review it");
            }
            if (enforceEntitlement) {
                // D2: strict mode blocks a mark without a live plan; the default allows it and flags at consume.
                assertLiveSubscription(m.studentId());
            }
        }
        for (MarkAttendanceRequest.Mark m : request.marks()) {
            AttendanceRecord record = records.findBySessionIdAndStudentId(sessionId, m.studentId())
                    .orElseGet(() -> records.save(
                            new AttendanceRecord(session.getOrganizationId(), sessionId, m.studentId())));
            record.mark(m.status(), caller.userId(), m.occurredAt());
        }
        return view(sessionId, caller);
    }

    /** An EXPIRED plan (or none) blocks attendance system-wide (blueprint §8.3). */
    private void assertLiveSubscription(Long studentId) {
        SubscriptionDto plan = domain.currentSubscription(studentId);
        if (plan == null || "EXPIRED".equalsIgnoreCase(plan.status())) {
            throw new ForbiddenException("Student " + studentId + " has no active subscription; attendance blocked");
        }
    }

    // ----------------------------------------------------------- submit

    /**
     * Finalize: the session becomes COMPLETED (partial submission allowed) and one
     * {@link AttendanceMarkedEvent} is published per marked record. Records are read-only afterwards.
     */
    @Transactional
    public AttendanceView submit(Long sessionId, CurrentUser caller, String idempotencyKey) {
        long orgId = tenant.orgId();
        // Write idempotency (Phase 13): a replayed submit (double-tap, offline retry) returns the
        // already-finalized view instead of a 409 — one finalize, one set of events, identical
        // response. Check-then-claim (never claim-then-read): on Postgres a unique-violation INSERT
        // aborts the transaction, so the common replay resolves via a plain SELECT and only a
        // first-timer attempts the claim. The claim shares this transaction; a rolled-back submit
        // releases the key.
        if (hasKey(idempotencyKey)) {
            if (clientOps.resultOf(orgId, idempotencyKey).isPresent()) {
                return view(sessionId, caller);
            }
            if (!clientOps.claim(orgId, idempotencyKey, SUBMIT_ENDPOINT)) {
                throw new ConflictException("This submit is already in progress; retry shortly.");
            }
        }

        Session session = requireOwnedSession(sessionId, caller, false); // teacher only
        if (!session.isPlanned()) {
            throw new ConflictException("Session " + sessionId + " is already " + session.getStatus());
        }
        session.complete();
        for (AttendanceRecord record : records.findBySessionId(sessionId)) {
            if (record.getStatus() == null) {
                continue; // partial submit: unmarked students produce no event
            }
            publisher.publishAttendanceMarked(new AttendanceMarkedEvent(
                    sessionId, session.getCourseId(), record.getStudentId(), safeRecipients(record.getStudentId()),
                    record.getStatus().name()));
        }
        if (hasKey(idempotencyKey)) {
            clientOps.saveResult(orgId, idempotencyKey, String.valueOf(sessionId));
        }
        return view(sessionId, caller);
    }

    private static boolean hasKey(String idempotencyKey) {
        return idempotencyKey != null && !idempotencyKey.isBlank();
    }

    // ---------------------------------------------------------- summary & history

    /** Marked outcomes per session for a student (Past-sessions badges), same scope as the summary. */
    @Transactional(readOnly = true)
    public List<com.aulara.session.dto.response.AttendanceHistoryEntry> history(Long studentId, CurrentUser caller) {
        return history(studentId, caller, null);
    }

    /**
     * With a checkpoint, only the attendance rows that changed since it (Phase 16). A correction
     * touches its record's {@code updatedAt}, so an amended mark shows up in the delta even though the
     * correction itself lives in another table.
     */
    @Transactional(readOnly = true)
    public List<com.aulara.session.dto.response.AttendanceHistoryEntry> history(
            Long studentId, CurrentUser caller, java.time.LocalDateTime updatedAfter) {
        assertStudentScope(studentId, caller);
        Map<Long, AttendanceStatus> corrected = corrections.effectiveByStudentSession(tenant.orgId(), studentId);
        List<AttendanceRecord> rows = updatedAfter == null
                ? records.findByStudentIdOrderByIdDesc(studentId)
                : records.findByStudentIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(studentId, updatedAfter);
        return rows.stream()
                .filter(r -> r.getStatus() != null)
                .map(r -> new com.aulara.session.dto.response.AttendanceHistoryEntry(
                        r.getSessionId(),
                        corrected.getOrDefault(r.getSessionId(), r.getStatus()),
                        r.getMarkedAt()))
                .toList();
    }

    /** Attendance rate for a student (dashboards). PRESENT + LATE count as attended. */
    @Transactional(readOnly = true)
    public AttendanceSummary summary(Long studentId, CurrentUser caller) {
        assertStudentScope(studentId, caller);
        // Counted from effective statuses, not the stored marks: a corrected record must move the rate,
        // otherwise the correction would be invisible in exactly the number families look at.
        Map<Long, AttendanceStatus> corrected = corrections.effectiveByStudentSession(tenant.orgId(), studentId);
        long present = 0;
        long absent = 0;
        long late = 0;
        for (AttendanceRecord record : records.findByStudentIdOrderByIdDesc(studentId)) {
            if (record.getStatus() == null) {
                continue;
            }
            AttendanceStatus effective = corrected.getOrDefault(record.getSessionId(), record.getStatus());
            switch (effective) {
                case PRESENT -> present++;
                case ABSENT -> absent++;
                case LATE -> late++;
            }
        }
        long total = present + absent + late;
        double rate = total == 0 ? 0.0 : Math.round((present + late) * 1000.0 / total) / 1000.0;
        return new AttendanceSummary(studentId, present, absent, late, total, rate);
    }

    // ---------------------------------------------------------- internal

    /** Row-level scope for student attendance data: admin, the student, or one of their guardians. */
    private void assertStudentScope(Long studentId, CurrentUser caller) {
        boolean allowed = switch (caller.role()) {
            case OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF -> true;
            case STUDENT -> caller.userId().equals(studentId);
            case PARENT -> domain.childIdsOf(caller.userId()).contains(studentId);
            default -> false;
        };
        if (!allowed) {
            throw new ForbiddenException("Not allowed to view attendance of student " + studentId);
        }
    }

    private Session requireOwnedSession(Long sessionId, CurrentUser caller, boolean allowAdmin) {
        Session session = sessions.findByIdAndOrganizationId(sessionId, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Session", sessionId));
        boolean owningTeacher = caller.role() == Role.TEACHER && session.getTeacherId().equals(caller.userId());
        boolean admin = allowAdmin && caller.role().isAdminLevel();
        // Phase K/E: a MARK_ATTENDANCE holder (front desk) may also act, bounded to their branch(es).
        // Off by default (the guard returns false), so this adds nothing until aulara.rbac.capabilities is on.
        boolean delegated = capabilityGuard.allows(Capability.MARK_ATTENDANCE)
                && !CurrentUserContext.outOfBranchScope(session.getBranchId());
        if (!(owningTeacher || admin || delegated)) {
            throw new ForbiddenException(allowAdmin
                    ? "Only the session's teacher or an admin may view its attendance"
                    : "Only the session's own teacher may record its attendance");
        }
        return session;
    }

    private List<Long> safeRecipients(Long studentId) {
        try {
            return domain.recipientsOf(studentId);
        } catch (RuntimeException ex) {
            return List.of(studentId);
        }
    }
}
