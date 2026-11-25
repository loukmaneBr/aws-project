package com.aulara.session.dto.request;

import com.aulara.session.domain.enums.ChangeRequestType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * Teacher's "Report a change" payload. {@code proposedStartTime} is required for RESCHEDULE;
 * {@code proposedTeacherId} is required for SUBSTITUTION (Phase 23).
 */
public record CreateChangeRequestRequest(
        @NotNull ChangeRequestType type,
        LocalDateTime proposedStartTime,
        Long proposedTeacherId,
        String note
) {
}
