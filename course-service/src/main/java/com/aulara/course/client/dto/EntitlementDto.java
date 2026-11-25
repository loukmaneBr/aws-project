package com.aulara.course.client.dto;

/** Slice of subscription-service's EntitlementResponse — one student's plan status on a course (Phase C, D3). */
public record EntitlementDto(Long studentId, String status) {
}
