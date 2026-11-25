package com.aulara.organization.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Platform-operator credentials. */
public record PlatformLoginRequest(
        @NotBlank String email,
        @NotBlank String password
) {
}
