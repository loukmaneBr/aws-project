package com.aulara.organization.domain.enums;

/**
 * Where a self-service signup stands in the platform's review (V17). {@code NONE} = never reviewed (every school
 * created by the platform itself, and every signup while {@code aulara.signup.require-approval} is off).
 */
public enum SignupReview {
    NONE,
    PENDING,
    APPROVED,
    REJECTED
}
