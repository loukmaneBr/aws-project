package com.aulara.user.domain.enums;

/** Soft-delete lifecycle: users are deactivated, never deleted (spec §1.1). */
public enum UserStatus {
    ACTIVE,
    INACTIVE
}
