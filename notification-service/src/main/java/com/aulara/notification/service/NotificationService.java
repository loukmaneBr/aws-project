package com.aulara.notification.service;

import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.security.Role;
import com.aulara.notification.client.AudienceResolver;
import com.aulara.notification.dispatch.NotificationSender;
import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.NotificationPreferences;
import com.aulara.notification.domain.enums.NotificationType;
import com.aulara.notification.domain.enums.RelatedEntityType;
import com.aulara.notification.dto.request.BroadcastRequest;
import com.aulara.notification.dto.response.NotificationResponse;
import com.aulara.notification.dto.response.PageResponse;
import com.aulara.notification.repository.NotificationPreferencesRepository;
import com.aulara.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class NotificationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final NotificationPreferencesRepository preferences;
    private final NotificationSender sender;
    private final AudienceResolver audience;
    private final TenantResolver tenant;

    public NotificationService(NotificationRepository notifications,
                               NotificationPreferencesRepository preferences,
                               NotificationSender sender, AudienceResolver audience,
                               TenantResolver tenant) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.sender = sender;
        this.audience = audience;
        this.tenant = tenant;
    }

    // ------------------------------------------------------------- fan-out

    /**
     * One persisted record per (de-duplicated) recipient, persist-before-dispatch: a dead SMS/email
     * provider can never lose the record (blueprint §11.3). Dispatch respects the user's toggles.
     */
    public void notifyAll(Collection<Long> recipientIds, NotificationType type, String title, String message,
                          RelatedEntityType relatedType, Long relatedId) {
        long orgId = tenant.orgId();
        Set<Long> unique = new LinkedHashSet<>(recipientIds);
        unique.remove(null);
        for (Long recipientId : unique) {
            Notification saved = notifications.save(
                    new Notification(orgId, recipientId, type, title, message, relatedType, relatedId));
            try {
                NotificationPreferences prefs = preferences.findById(recipientId)
                        .orElseGet(() -> new NotificationPreferences(recipientId, orgId));
                sender.dispatch(saved, prefs.isPushEnabled(), prefs.isEmailEnabled());
            } catch (RuntimeException ex) {
                log.warn("dispatch failed for notification {} (record persisted): {}", saved.getId(), ex.toString());
            }
        }
    }

    // ------------------------------------------------------------ read API

    public PageResponse<NotificationResponse> list(Long userId, boolean unreadOnly, int page, int size,
                                                   java.time.LocalDateTime updatedAfter, boolean includeSendStatus) {
        long orgId = tenant.orgId();
        var pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        // A checkpointed sync asks "what changed", which includes rows that became read — so the
        // delta stream deliberately ignores the unread filter rather than hiding those updates.
        Page<Notification> result;
        if (updatedAfter != null) {
            result = notifications.findByOrganizationIdAndRecipientUserIdAndUpdatedAtGreaterThanOrderByUpdatedAtAsc(
                    orgId, userId, updatedAfter, pageable);
        } else {
            result = unreadOnly
                ? notifications.findByOrganizationIdAndRecipientUserIdAndReadFalseOrderByCreatedAtDesc(orgId, userId, pageable)
                : notifications.findByOrganizationIdAndRecipientUserIdOrderByCreatedAtDesc(orgId, userId, pageable);
        }
        // Send status is a staff/ops view — never exposed to parents or students (Phase 24 §921).
        return PageResponse.from(result, n -> NotificationResponse.of(n, includeSendStatus));
    }

    public long unreadCount(Long userId) {
        return notifications.countByOrganizationIdAndRecipientUserIdAndReadFalse(tenant.orgId(), userId);
    }

    public void markRead(Long userId, String notificationId) {
        long orgId = tenant.orgId();
        Notification notification = notifications.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", notificationId));
        // Cross-tenant records are invisible, not merely forbidden: a foreign org sees a 404.
        if (!notification.getOrganizationId().equals(orgId)) {
            throw new ResourceNotFoundException("Notification", notificationId);
        }
        if (!notification.getRecipientUserId().equals(userId)) {
            throw new ForbiddenException("Not your notification");
        }
        notification.markRead();
        notifications.save(notification);
    }

    public long markAllRead(Long userId) {
        List<Notification> unread = notifications.findByOrganizationIdAndRecipientUserIdAndReadFalse(tenant.orgId(), userId);
        unread.forEach(Notification::markRead);
        notifications.saveAll(unread);
        return unread.size();
    }

    // ----------------------------------------------------------- broadcast

    /** Admin composer: resolve the audience (roles | explicit ids | ALL) and fan out. */
    public long broadcast(BroadcastRequest request) {
        Set<Long> recipients = new LinkedHashSet<>();
        if (Boolean.TRUE.equals(request.all())) {
            for (Role role : Role.values()) {
                recipients.addAll(audience.idsOf(role));
            }
        } else {
            if (request.roles() != null) {
                for (Role role : request.roles()) {
                    recipients.addAll(audience.idsOf(role));
                }
            }
            if (request.userIds() != null) {
                recipients.addAll(request.userIds());
            }
        }
        if (recipients.isEmpty()) {
            throw new BadRequestException("Broadcast audience is empty: set all=true, roles or userIds");
        }
        NotificationType type = request.type() != null ? request.type() : NotificationType.INFO;
        notifyAll(recipients, type, request.title(), request.message(), RelatedEntityType.BROADCAST, null);
        return recipients.size();
    }

    // --------------------------------------------------------- preferences

    public NotificationPreferences preferencesOf(Long userId) {
        return preferences.findById(userId).orElseGet(() -> new NotificationPreferences(userId, tenant.orgId()));
    }

    public NotificationPreferences updatePreferences(Long userId, Boolean inApp, Boolean push, Boolean email,
                                                     Boolean attendance) {
        // The mandatory-channel floor (§916): the in-app bell is the minimum for safety alerts and
        // cannot be turned off. Rejected at the write, so no one can drop a minor's guardian below it.
        if (Boolean.FALSE.equals(inApp)) {
            throw new BadRequestException("In-app alerts are the mandatory minimum and cannot be disabled");
        }
        NotificationPreferences prefs = preferencesOf(userId);
        prefs.update(inApp, push, email, attendance);
        return preferences.save(prefs);
    }
}
