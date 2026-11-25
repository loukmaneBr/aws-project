package com.aulara.user.dto.request;

import jakarta.validation.constraints.Email;

import java.time.LocalDate;
import java.util.List;

/**
 * PATCH payload — every field optional; only non-null fields are applied. {@code branchIds} replaces a
 * BRANCH_MANAGER / STAFF / TEACHER's campus scope (an empty list makes them organization-wide again); it is
 * {@code null} when the caller does not touch it.
 */
public record UpdateUserRequest(
        String name,
        @Email String email,
        String phone,
        String subjectArea,
        LocalDate dateOfBirth,
        List<Long> branchIds
) {
    /** Pre-scoping constructor (no branch change). */
    public UpdateUserRequest(String name, String email, String phone, String subjectArea, LocalDate dateOfBirth) {
        this(name, email, phone, subjectArea, dateOfBirth, null);
    }
}
