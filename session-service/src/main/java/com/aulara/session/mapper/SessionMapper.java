package com.aulara.session.mapper;

import com.aulara.session.domain.entity.Session;
import com.aulara.session.dto.response.SessionResponse;

public final class SessionMapper {

    private SessionMapper() {
    }

    public static SessionResponse toResponse(Session s, String courseName) {
        return new SessionResponse(s.getId(), s.getCourseId(), s.getGroupId(), courseName, s.getTeacherId(),
                s.getRoomId(), s.getOriginalTeacherId(), s.getSubstituteTeacherId(), s.getMakeupForSessionId(),
                s.getStartTime(), s.getEndTime(), s.getStatus(), s.getSupersededBySessionId(),
                s.getUpdatedAt());
    }

    public static SessionResponse toResponse(Session s) {
        return toResponse(s, null);
    }
}
