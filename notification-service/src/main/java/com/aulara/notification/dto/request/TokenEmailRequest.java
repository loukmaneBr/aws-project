package com.aulara.notification.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A token email request from a trusted service (Phase 25 signup / auth password-reset): who to mail,
 * which org names the sender, and the tokenized action link to embed.
 */
public record TokenEmailRequest(
        @NotBlank @Email String email,
        @NotNull Long organizationId,
        @NotBlank String link) {
}
