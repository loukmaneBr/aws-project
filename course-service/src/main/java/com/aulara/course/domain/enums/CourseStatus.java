package com.aulara.course.domain.enums;

/**
 * A course's lifecycle. Courses are never hard-deleted (history and past enrollments are preserved);
 * {@code ARCHIVED} hides a course from listings and blocks new enrollment (Phase 06).
 */
public enum CourseStatus {
    ACTIVE,
    ARCHIVED
}
