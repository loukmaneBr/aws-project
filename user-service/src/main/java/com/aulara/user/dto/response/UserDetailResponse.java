package com.aulara.user.dto.response;

import com.aulara.common.security.Capability;
import com.aulara.common.security.Role;
import com.aulara.user.domain.enums.StudentType;
import com.aulara.user.domain.enums.UserStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDate;
import java.util.List;

/**
 * Role-aware detail view used by {@code /me} and the admin detail endpoint. Profile fields are
 * populated per role; null sections are omitted from the JSON.
 *
 * <p>{@code branchIds} and {@code capabilities} are present for BRANCH_MANAGER, STAFF and TEACHER accounts: an
 * empty {@code branchIds} means organization-wide, an empty {@code capabilities} means none delegated.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserDetailResponse(
        Long id,
        String name,
        String email,
        String phone,
        Role role,
        UserStatus status,
        // STUDENT
        StudentType studentType,
        LocalDate dateOfBirth,
        List<GuardianResponse> guardians,
        // TEACHER
        String subjectArea,
        // PARENT
        List<ChildResponse> children,
        // BRANCH_MANAGER / STAFF / TEACHER
        List<Long> branchIds,
        List<Capability> capabilities
) {
}
