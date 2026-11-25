package com.aulara.session.dto.response;

/** A student's attendance rate for the home/dashboard summaries (prototype §5.1). */
public record AttendanceSummary(
        Long studentId,
        long present,
        long absent,
        long late,
        long totalMarked,
        double attendanceRate
) {
}
