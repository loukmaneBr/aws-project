package com.aulara.session.dto.response;

import com.aulara.session.domain.enums.SessionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/** {@code courseName} is populated on single-session reads (resolved from course-service). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SessionResponse(
        Long id,
        Long courseId,
        Long groupId,
        String courseName,
        Long teacherId,
        Long roomId,
        Long originalTeacherId,
        Long substituteTeacherId,
        Long makeupForSessionId,
        LocalDateTime startTime,
        LocalDateTime endTime,
        SessionStatus status,
        Long supersededBySessionId,
        /** Server-clock checkpoint for offline sync (Phase 16). */
        LocalDateTime updatedAt
) {
}
