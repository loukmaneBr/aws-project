package com.aulara.session.controller;

import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.session.dto.request.CorrectAttendanceRequest;
import com.aulara.session.dto.request.MarkAttendanceRequest;
import com.aulara.session.dto.response.AttendanceSummary;
import com.aulara.session.dto.response.AttendanceView;
import com.aulara.session.dto.response.CorrectionResponse;
import com.aulara.session.service.AttendanceCorrectionService;
import com.aulara.session.service.AttendanceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AttendanceController {

    private final AttendanceService service;
    private final AttendanceCorrectionService corrections;

    public AttendanceController(AttendanceService service, AttendanceCorrectionService corrections) {
        this.service = service;
        this.corrections = corrections;
    }

    /** Roster + current marks + progress (owning teacher or admin — enforced in the service). */
    @GetMapping("/sessions/{sessionId}/attendance")
    public AttendanceView view(@PathVariable Long sessionId) {
        CurrentUser me = CurrentUserContext.require();
        return service.view(sessionId, me);
    }

    /** Bulk upsert of marks; owning teacher only, PLANNED sessions only, partial allowed. */
    @PutMapping("/sessions/{sessionId}/attendance")
    public AttendanceView mark(@PathVariable Long sessionId, @Valid @RequestBody MarkAttendanceRequest request) {
        CurrentUser me = CurrentUserContext.require();
        return service.mark(sessionId, request, me);
    }

    /** Finalize -> session COMPLETED; one AttendanceMarkedEvent per marked record. */
    @PostMapping("/sessions/{sessionId}/attendance/submit")
    public AttendanceView submit(@PathVariable Long sessionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CurrentUser me = CurrentUserContext.require();
        return service.submit(sessionId, me, idempotencyKey);
    }

    /**
     * Correct a finalized mark (Phase 15) — admin/staff only, within the correction window. The
     * original record is kept; a correction is appended and the effective status is derived from it.
     */
    @PostMapping("/sessions/{sessionId}/attendance/corrections")
    public CorrectionResponse correct(@PathVariable Long sessionId,
                                      @Valid @RequestBody CorrectAttendanceRequest request) {
        CurrentUser me = CurrentUserContext.require();
        return CorrectionResponse.of(corrections.correct(sessionId, request, me));
    }

    /** Attendance rate for a student (admin | the student | a guardian). */
    @GetMapping("/attendance/students/{studentId}/summary")
    public AttendanceSummary summary(@PathVariable Long studentId) {
        CurrentUser me = CurrentUserContext.require();
        return service.summary(studentId, me);
    }

    /** Marked outcomes per session (the Past-sessions badges) — same scoping as the summary. */
    @GetMapping("/attendance/students/{studentId}")
    public java.util.List<com.aulara.session.dto.response.AttendanceHistoryEntry> history(
            @PathVariable Long studentId,
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            java.time.LocalDateTime updatedAfter) {
        CurrentUser me = CurrentUserContext.require();
        return service.history(studentId, me, updatedAfter);
    }
}
