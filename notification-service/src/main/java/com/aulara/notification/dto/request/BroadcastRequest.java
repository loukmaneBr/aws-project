package com.aulara.notification.dto.request;

import com.aulara.common.security.Role;
import com.aulara.notification.domain.enums.NotificationType;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** Admin composer payload: audience = all | roles | explicit userIds (combinable). */
public record BroadcastRequest(
        Boolean all,
        List<Role> roles,
        List<Long> userIds,
        NotificationType type,
        @NotBlank String title,
        @NotBlank String message
) {
}
