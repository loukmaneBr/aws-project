package com.aulara.payment.client.dto;

/** Slice of user-service's UserResponse. */
public record UserDto(Long id, String name, String email, String phone, String role, String status) {
}
