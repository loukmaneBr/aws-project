package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A public signup (Phase 25): the organization (name + slug + timezone) and its first owner
 * (name + email + password). One request creates the whole tenant shell, pending email verification.
 */
public record SignupRequest(
        @NotBlank @Size(max = 120) String orgName,
        @NotBlank @Size(min = 3, max = 50) String slug,
        @NotBlank String timezone,
        @NotBlank @Size(max = 120) String ownerName,
        @NotBlank @Email @Size(max = 255) String ownerEmail,
        @NotBlank @Size(min = 8, max = 100) String ownerPassword) {
}
