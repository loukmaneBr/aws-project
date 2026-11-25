package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * Reschedule body — the new PLANNED session's time. {@code newEndTime} defaults to +1h.
 * {@code newRoomId} overrides the room; when omitted the replacement keeps the original session's room.
 */
public record RescheduleRequest(
        @NotNull LocalDateTime newStartTime,
        LocalDateTime newEndTime,
        Long newRoomId
) {
}
