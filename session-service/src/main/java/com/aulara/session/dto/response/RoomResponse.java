package com.aulara.session.dto.response;

/** A room (Phase 21). */
public record RoomResponse(
        Long id,
        Long branchId,
        String name,
        boolean active
) {
}
