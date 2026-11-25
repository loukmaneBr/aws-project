package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Update a room's name and active flag (Phase 21). The branch never moves. */
public record UpdateRoomRequest(
        @NotBlank String name,
        boolean active
) {
}
