package com.aulara.course.client.dto;

/** Slice of user-service's GuardianResponse. */
public record GuardianDto(Long userId, String name, String email, String phone) {
}
