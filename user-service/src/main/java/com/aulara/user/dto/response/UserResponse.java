package com.aulara.user.dto.response;

import com.aulara.common.security.Role;
import com.aulara.user.domain.enums.UserStatus;

/** Public view of a user — the password is never exposed. */
public record UserResponse(Long id, String name, String email, String phone, Role role, UserStatus status) {
}
