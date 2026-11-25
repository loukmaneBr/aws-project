package com.aulara.session.dto.request;

import com.aulara.session.domain.enums.AttendanceStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

/** Bulk upsert of marks; partial arrays are allowed (the UI marks some, then submits). */
public record MarkAttendanceRequest(
        @NotEmpty @Valid List<Mark> marks
) {
    /** {@code occurredAt} is the client's real mark time (Phase 13); null defaults to server time. */
    public record Mark(@NotNull Long studentId, @NotNull AttendanceStatus status, LocalDateTime occurredAt) {
        /** Convenience for callers with no client time (defaults occurredAt to server time on mark). */
        public Mark(Long studentId, AttendanceStatus status) {
            this(studentId, status, null);
        }
    }
}
