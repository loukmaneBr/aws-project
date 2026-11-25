package com.aulara.notification.dto.response;

import com.aulara.notification.domain.SendStatus;
import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.SendState;

import java.time.LocalDateTime;

/** Per-channel delivery status, exposed on notification reads for staff (Phase 24) — never to parents. */
public record SendStatusView(Channel channel, SendState state, int attempts, String lastError,
                             LocalDateTime sentAt) {
    public static SendStatusView of(SendStatus s) {
        return new SendStatusView(s.getChannel(), s.getState(), s.getAttempts(), s.getLastError(), s.getSentAt());
    }
}
