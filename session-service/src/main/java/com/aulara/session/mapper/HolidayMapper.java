package com.aulara.session.mapper;

import com.aulara.session.domain.entity.OrgHoliday;
import com.aulara.session.dto.response.HolidayResponse;

public final class HolidayMapper {

    private HolidayMapper() {
    }

    public static HolidayResponse toResponse(OrgHoliday holiday) {
        return new HolidayResponse(holiday.getId(), holiday.getDate(), holiday.getLabel());
    }
}
