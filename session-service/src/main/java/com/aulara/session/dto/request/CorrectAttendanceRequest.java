package com.aulara.session.dto.request;

import com.aulara.session.domain.enums.AttendanceStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Correct one finalized attendance mark (Phase 15). {@code reason} is mandatory — a correction that
 * cannot be explained is not auditable — and stays internal. {@code correctionId} is the client's op
 * id: replaying it returns the original correction instead of applying a second pack delta.
 */
public record CorrectAttendanceRequest(
        @NotNull Long studentId,
        @NotNull AttendanceStatus newStatus,
        @NotBlank @Size(max = 500) String reason,
        @NotNull UUID correctionId
) {
}
