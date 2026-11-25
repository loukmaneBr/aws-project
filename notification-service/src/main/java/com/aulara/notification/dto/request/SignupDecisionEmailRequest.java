package com.aulara.notification.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * The platform's decision on a school signup, mailed to the owner. The school name travels with the request because a
 * rejected signup is purged before the mail is sent, so it can no longer be looked up. {@code link} is the sign-in
 * link for an approval and unused for a rejection; {@code note} is the reason for a rejection.
 */
public record SignupDecisionEmailRequest(
        @NotBlank @Email String email,
        @NotBlank String organizationName,
        boolean approved,
        String note,
        String link) {
}
