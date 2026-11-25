package com.aulara.session.dto.response;

import com.aulara.session.domain.entity.TeacherAvailability;

import java.time.LocalTime;

/** A teacher's working-hours window (Phase L). */
public record AvailabilityResponse(
        Long id,
        Long teacherUserId,
        Integer dayOfWeek,
        LocalTime startTime,
        LocalTime endTime,
        Long branchId
) {
    public static AvailabilityResponse of(TeacherAvailability a) {
        return new AvailabilityResponse(a.getId(), a.getTeacherUserId(), a.getDayOfWeek(),
                a.getStartTime(), a.getEndTime(), a.getBranchId());
    }
}
