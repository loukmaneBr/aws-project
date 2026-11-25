package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * Admin "New Session" payload. The session belongs to a group; its teacher and branch are auto-assigned
 * from that group (spec §3 Sessions). {@code endTime} is optional and defaults to one hour after start.
 */
public record CreateSessionRequest(
        @NotNull Long groupId,
        @NotNull LocalDateTime startTime,
        LocalDateTime endTime,
        Long roomId,
        Long makeupForSessionId
) {
}
