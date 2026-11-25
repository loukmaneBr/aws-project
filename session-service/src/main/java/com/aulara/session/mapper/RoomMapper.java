package com.aulara.session.mapper;

import com.aulara.session.domain.entity.Room;
import com.aulara.session.dto.response.RoomResponse;

public final class RoomMapper {

    private RoomMapper() {
    }

    public static RoomResponse toResponse(Room room) {
        return new RoomResponse(room.getId(), room.getBranchId(), room.getName(), room.isActive());
    }
}
