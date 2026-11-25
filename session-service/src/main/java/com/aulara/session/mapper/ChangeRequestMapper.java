package com.aulara.session.mapper;

import com.aulara.session.domain.entity.SessionChangeRequest;
import com.aulara.session.dto.response.ChangeRequestResponse;

public final class ChangeRequestMapper {

    private ChangeRequestMapper() {
    }

    public static ChangeRequestResponse toResponse(SessionChangeRequest r) {
        return new ChangeRequestResponse(r.getId(), r.getSessionId(), r.getRequestedByUserId(), r.getType(),
                r.getProposedStartTime(), r.getProposedTeacherId(), r.getNote(), r.getStatus(), r.getCreatedAt());
    }
}
