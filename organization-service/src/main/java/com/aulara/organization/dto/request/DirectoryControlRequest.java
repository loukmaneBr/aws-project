package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Size;

/**
 * Platform control of a school's public-directory presence. {@code blocked} hides it regardless of the owner's own
 * opt-in (a reason is then mandatory); {@code featured} lists it first. The owner's choice is never modified.
 *
 * <p>Both flags are nullable on purpose: an omitted flag means "leave it as it is", so featuring a school does not
 * have to restate whether it is blocked (and vice versa). They are not primitives because Jackson 3 refuses a missing
 * primitive outright.
 */
public record DirectoryControlRequest(Boolean blocked, @Size(max = 255) String reason, Boolean featured) {
}
