package com.aulara.organization.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The platform operator gives a school it created its FIRST owner (an active OWNER account, able to log in at
 * once). The operator vouches for the person, so there is no email-verification step — that funnel is for schools
 * that sign THEMSELVES up.
 */
public record ProvisionSchoolOwnerRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(min = 8, max = 128) String password
) {
}
