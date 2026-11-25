package com.aulara.user.dto.request;

import com.aulara.common.security.Capability;
import com.aulara.common.security.Role;
import com.aulara.user.domain.enums.CapabilityPreset;
import com.aulara.user.domain.enums.StudentType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

/**
 * Admin "New User" payload. Conditional rules enforced in the service layer: role STUDENT requires
 * {@code studentType}; MINOR requires ≥1 guardian and forbids credentials; every other role requires
 * email + password; {@code subjectArea} applies to TEACHER only; {@code branchIds} (optional) scope
 * BRANCH_MANAGER / STAFF / TEACHER to specific branches — empty means organization-wide. A
 * {@code capabilityPreset} and/or explicit {@code capabilities} (Phase K) grant delegable write powers
 * to STAFF / BRANCH_MANAGER / TEACHER — the two are unioned; admins hold all implicitly.
 */
public record AdminCreateUserRequest(
        @NotBlank String name,
        @Email String email,
        @jakarta.validation.constraints.Size(min = 8, max = 100) String password,
        String phone,
        @NotNull Role role,
        StudentType studentType,
        LocalDate dateOfBirth,
        String subjectArea,
        List<Long> guardianUserIds,
        List<Long> branchIds,
        CapabilityPreset capabilityPreset,
        List<Capability> capabilities
) {

    /** Pre-K constructor (no capability preset/list). */
    public AdminCreateUserRequest(String name, String email, String password, String phone, Role role,
                                  StudentType studentType, LocalDate dateOfBirth, String subjectArea,
                                  List<Long> guardianUserIds, List<Long> branchIds) {
        this(name, email, password, phone, role, studentType, dateOfBirth, subjectArea, guardianUserIds,
                branchIds, null, null);
    }

    /** Pre-E constructor (no branch scoping, no capabilities). */
    public AdminCreateUserRequest(String name, String email, String password, String phone, Role role,
                                  StudentType studentType, LocalDate dateOfBirth, String subjectArea,
                                  List<Long> guardianUserIds) {
        this(name, email, password, phone, role, studentType, dateOfBirth, subjectArea, guardianUserIds,
                null, null, null);
    }
}
