package com.aulara.session.dto.response;

import com.aulara.session.domain.enums.AttendanceStatus;
import com.aulara.session.domain.enums.SessionStatus;

import java.util.List;

/** The attendance screen payload: roster merged with current marks + the live progress counter. */
public record AttendanceView(
        Long sessionId,
        SessionStatus sessionStatus,
        int totalStudents,
        int markedCount,
        List<Entry> entries
) {
    public record Entry(Long studentId, String name, AttendanceStatus status) {
    }
}
