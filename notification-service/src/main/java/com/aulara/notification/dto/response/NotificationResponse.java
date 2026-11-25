package com.aulara.notification.dto.response;

import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.enums.NotificationType;
import com.aulara.notification.domain.enums.RelatedEntityType;

import java.time.LocalDateTime;
import java.util.List;

public record NotificationResponse(
        String id,
        NotificationType type,
        String title,
        String message,
        RelatedEntityType relatedEntityType,
        Long relatedEntityId,
        boolean read,
        LocalDateTime createdAt,
        /** Server-clock checkpoint for offline sync (Phase 16) — changes when the row is marked read. */
        LocalDateTime updatedAt,
        /** Per-channel delivery status (Phase 24) — populated for staff only; null for parents/students. */
        List<SendStatusView> sendStatuses
) {
    /** Read view without delivery status (parents/students). */
    public static NotificationResponse of(Notification n) {
        return of(n, false);
    }

    public static NotificationResponse of(Notification n, boolean includeSendStatus) {
        List<SendStatusView> statuses = includeSendStatus
                ? n.getSendStatuses().stream().map(SendStatusView::of).toList()
                : null;
        return new NotificationResponse(n.getId(), n.getType(), n.getTitle(), n.getMessage(),
                n.getRelatedEntityType(), n.getRelatedEntityId(), n.isRead(), n.getCreatedAt(),
                n.getUpdatedAt(), statuses);
    }
}
