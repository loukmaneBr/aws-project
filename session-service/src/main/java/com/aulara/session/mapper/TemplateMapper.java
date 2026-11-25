package com.aulara.session.mapper;

import com.aulara.session.domain.entity.ScheduleTemplate;
import com.aulara.session.dto.response.TemplateResponse;

public final class TemplateMapper {

    private TemplateMapper() {
    }

    public static TemplateResponse toResponse(ScheduleTemplate t) {
        return new TemplateResponse(t.getId(), t.getCourseId(), t.getGroupId(), t.getTeacherId(), t.getRoomId(),
                t.getBranchId(), t.getWeekday(), t.getStartTime(), t.getDurationMinutes(), t.getActiveFrom(),
                t.getActiveUntil(), t.isActive());
    }
}
