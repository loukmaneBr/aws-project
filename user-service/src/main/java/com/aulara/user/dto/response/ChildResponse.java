package com.aulara.user.dto.response;

import com.aulara.user.domain.enums.StudentType;

import java.time.LocalDate;

/** A guardian's child. {@code studentId} is the child's user id (the system-wide studentId). */
public record ChildResponse(Long studentId, String name, StudentType type, LocalDate dateOfBirth) {
}
