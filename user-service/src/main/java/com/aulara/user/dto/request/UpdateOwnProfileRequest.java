package com.aulara.user.dto.request;

import jakarta.validation.constraints.Size;

/**
 * What a signed-in person may change about themselves: their display name and phone number, nothing else. The login
 * email, role, status, branches and capabilities are the school's to manage, so they are deliberately not here (and
 * anything else sent is ignored). Every field is optional; a blank phone clears it, a blank name is refused.
 */
public record UpdateOwnProfileRequest(
        @Size(max = 255) String name,
        @Size(max = 50) String phone
) {
}
