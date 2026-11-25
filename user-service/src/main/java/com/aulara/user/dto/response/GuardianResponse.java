package com.aulara.user.dto.response;

/** One guardian of a student. */
public record GuardianResponse(Long userId, String name, String email, String phone) {
}
