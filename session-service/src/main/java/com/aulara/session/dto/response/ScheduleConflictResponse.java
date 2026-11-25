package com.aulara.session.dto.response;

import java.time.LocalDateTime;

/**
 * The actionable 409 body for a scheduling conflict (Phase 21): it names the blocker so the client can
 * point the user straight at it. {@code resource} is {@code TEACHER} or {@code ROOM}.
 */
public record ScheduleConflictResponse(
        int status,
        String code,
        String message,
        String resource,
        Long resourceId,
        Long conflictingSessionId,
        LocalDateTime conflictStart,
        LocalDateTime conflictEnd
) {
}
