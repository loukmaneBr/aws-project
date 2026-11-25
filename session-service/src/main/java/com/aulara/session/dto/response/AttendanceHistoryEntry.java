package com.aulara.session.dto.response;

import com.aulara.session.domain.enums.AttendanceStatus;

import java.time.LocalDateTime;

/** One past attendance outcome for a student (the Past-sessions badge, prototype §5.2). */
public record AttendanceHistoryEntry(Long sessionId, AttendanceStatus status, LocalDateTime markedAt) {
}
