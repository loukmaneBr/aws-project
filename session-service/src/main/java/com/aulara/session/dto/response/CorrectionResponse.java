package com.aulara.session.dto.response;

import com.aulara.session.domain.entity.AttendanceCorrection;
import com.aulara.session.domain.enums.AttendanceStatus;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * An applied correction, as returned to the admin who made it. Includes {@code reason} because this
 * is the internal, admin-facing view — the guardian-facing notification deliberately omits it.
 */
public record CorrectionResponse(
        UUID correctionId,
        Long sessionId,
        Long studentId,
        AttendanceStatus oldStatus,
        AttendanceStatus newStatus,
        String reason,
        Long correctedByUserId,
        LocalDateTime correctedAt
) {
    public static CorrectionResponse of(AttendanceCorrection correction) {
        return new CorrectionResponse(correction.getCorrectionId(), correction.getSessionId(),
                correction.getStudentId(), correction.getOldStatus(), correction.getNewStatus(),
                correction.getReason(), correction.getCorrectedByUserId(), correction.getCreatedAt());
    }
}
