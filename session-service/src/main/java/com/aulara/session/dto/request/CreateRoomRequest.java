package com.aulara.session.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Create a room in a branch (Phase 21). Name is unique within the branch. */
public record CreateRoomRequest(
        @NotNull Long branchId,
        @NotBlank String name
) {
}
