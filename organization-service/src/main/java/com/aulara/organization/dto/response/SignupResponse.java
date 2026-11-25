package com.aulara.organization.dto.response;

/**
 * The funnel's state to the client: {@code pending_verification} after signup/resend,
 * {@code trialing} after a successful verify (the owner may now log in with the slug).
 */
public record SignupResponse(String status, String slug) {
}
