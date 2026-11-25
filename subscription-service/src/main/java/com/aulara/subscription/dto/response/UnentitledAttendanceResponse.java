package com.aulara.subscription.dto.response;

import com.aulara.subscription.domain.entity.UnentitledAttendance;

import java.time.LocalDateTime;

/** One entry in the admin "à traiter" queue of unbilled PRESENT marks (Phase C). */
public record UnentitledAttendanceResponse(
        Long id,
        Long sessionId,
        Long courseId,
        Long studentId,
        String reason,
        LocalDateTime flaggedAt
) {
    public static UnentitledAttendanceResponse of(UnentitledAttendance u) {
        return new UnentitledAttendanceResponse(u.getId(), u.getSessionId(), u.getCourseId(),
                u.getStudentId(), u.getReason(), u.getFlaggedAt());
    }
}
