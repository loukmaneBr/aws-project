package com.aulara.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * {@code organizationSlug} selects the tenant to authenticate against (branded login, Phase 04).
 * It is optional during the rollout window: when omitted the default organization is used, so the
 * existing center logs in exactly as before.
 */
public record LoginRequest(
        @Email @NotBlank String email,
        @NotBlank String password,
        String organizationSlug
) {
}
