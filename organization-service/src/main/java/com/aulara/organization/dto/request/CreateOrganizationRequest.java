package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * Provisioning payload. {@code slug} is validated for shape and reserved words and must be unique;
 * {@code timezone} must be a valid IANA zone id; {@code defaultBranchName} is optional ("Main" when
 * blank) — every organization is created with one branch.
 */
public record CreateOrganizationRequest(
        @NotBlank String slug,
        @NotBlank String name,
        @NotBlank String timezone,
        String defaultBranchName
) {
}
