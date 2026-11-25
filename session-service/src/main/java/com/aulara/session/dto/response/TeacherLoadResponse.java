package com.aulara.session.dto.response;

/** A teacher's scheduled load over a window (Phase L): how many sessions and how many minutes. */
public record TeacherLoadResponse(Long teacherUserId, long sessionCount, long totalMinutes) {
}
