package com.aulara.session.dto.response;

import com.aulara.session.domain.enums.ChangeRequestStatus;
import com.aulara.session.domain.enums.ChangeRequestType;

import java.time.LocalDateTime;

public record ChangeRequestResponse(
        Long id,
        Long sessionId,
        Long requestedByUserId,
        ChangeRequestType type,
        LocalDateTime proposedStartTime,
        Long proposedTeacherId,
        String note,
        ChangeRequestStatus status,
        LocalDateTime createdAt
) {
}
