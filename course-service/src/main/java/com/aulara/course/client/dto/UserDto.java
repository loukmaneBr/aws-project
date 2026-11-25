package com.aulara.course.client.dto;

/**
 * The slice of user-service's {@code UserResponse} this service needs. Deserialized by field name —
 * deliberately a local copy, not a shared class, to keep service contracts independent.
 */
public record UserDto(Long id, String name, String email, String phone, String role) {
}
