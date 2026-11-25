package com.aulara.user.mapper;

import com.aulara.user.domain.entity.User;
import com.aulara.user.dto.response.UserResponse;

public final class UserMapper {

    private UserMapper() {
    }

    public static UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getPhone(),
                user.getRole(), user.getStatus());
    }
}
