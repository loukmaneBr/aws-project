package com.aulara.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Service-to-service owner provisioning during signup (Phase 25): create the INACTIVE OWNER of a new
 * org. Trusted-network only ({@code /internal/users}); carries the explicit org id (no tenant context).
 */
public record ProvisionOwnerRequest(
        @NotNull Long organizationId,
        @NotBlank String name,
        @NotBlank @Email String email,
        @NotBlank String password) {
}
