package com.aulara.subscription.client.dto;

/** Slice of user-service's UserResponse. */
public record UserDto(Long id, String name, String email, String phone, String role) {
}
