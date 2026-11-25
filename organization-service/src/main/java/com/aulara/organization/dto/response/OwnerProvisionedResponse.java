package com.aulara.organization.dto.response;

/** The new owner's user id (in user-service) and login email. The password is never echoed. */
public record OwnerProvisionedResponse(Long userId, String email, String organizationSlug) {
}
