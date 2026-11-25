package com.aulara.notification.domain;

import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.NotificationType;
import com.aulara.notification.domain.enums.RelatedEntityType;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One notification for one recipient (spec §1.5). Write-once except the {@code read} flag —
 * queried almost exclusively by (tenant, recipient) and time, hence the compound indexes lead with
 * {@code organizationId} so every bell query is served by the index and never crosses tenants.
 */
@Document(collection = "notifications")
@CompoundIndexes({
        @CompoundIndex(name = "idx_org_recipient_created",
                def = "{'organizationId': 1, 'recipientUserId': 1, 'createdAt': -1}"),
        @CompoundIndex(name = "idx_org_recipient_read",
                def = "{'organizationId': 1, 'recipientUserId': 1, 'read': 1}"),
        // Phase 16: the sync checkpoint query — "my bell rows changed since T".
        @CompoundIndex(name = "idx_org_recipient_updated",
                def = "{'organizationId': 1, 'recipientUserId': 1, 'updatedAt': -1}")
})
public class Notification {

    @Id
    private String id;

    private Long organizationId;
    private Long recipientUserId;
    private NotificationType type;
    private String title;
    private String message;
    private RelatedEntityType relatedEntityType;
    private Long relatedEntityId;
    private boolean read;
    private LocalDateTime createdAt;
    /**
     * Server-clock last-change time (Phase 16). The bell is a sync stream and its rows <em>do</em>
     * change — marking one read is an update the client must see — so it needs its own checkpoint
     * field rather than reusing {@code createdAt}.
     */
    private LocalDateTime updatedAt;

    /**
     * Per-channel outbound delivery status (Phase 24). The in-app bell needs no entry — persisting
     * the row <em>is</em> its delivery; this tracks email (and, later, push). Empty on pre-Phase-24
     * rows and whenever real dispatch is disabled (log mode).
     */
    private List<SendStatus> sendStatuses = new ArrayList<>();

    protected Notification() {
        // for the mapping framework
    }

    public Notification(Long organizationId, Long recipientUserId, NotificationType type, String title, String message,
                        RelatedEntityType relatedEntityType, Long relatedEntityId) {
        this.organizationId = organizationId;
        this.recipientUserId = recipientUserId;
        this.type = type;
        this.title = title;
        this.message = message;
        this.relatedEntityType = relatedEntityType;
        this.relatedEntityId = relatedEntityId;
        this.read = false;
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public String getId() {
        return id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public Long getRecipientUserId() {
        return recipientUserId;
    }

    public NotificationType getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public String getMessage() {
        return message;
    }

    public RelatedEntityType getRelatedEntityType() {
        return relatedEntityType;
    }

    public Long getRelatedEntityId() {
        return relatedEntityId;
    }

    public boolean isRead() {
        return read;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt != null ? updatedAt : createdAt; // pre-Phase-16 documents
    }

    public void markRead() {
        this.read = true;
        this.updatedAt = LocalDateTime.now();
    }

    public List<SendStatus> getSendStatuses() {
        return sendStatuses != null ? sendStatuses : List.of();
    }

    public SendStatus sendStatusFor(Channel channel) {
        if (sendStatuses == null) {
            return null;
        }
        return sendStatuses.stream().filter(s -> s.getChannel() == channel).findFirst().orElse(null);
    }

    /** Upsert one channel's status (there is at most one row per channel). */
    public void recordSendStatus(SendStatus status) {
        if (sendStatuses == null) {
            sendStatuses = new ArrayList<>();
        }
        sendStatuses.removeIf(s -> s.getChannel() == status.getChannel());
        sendStatuses.add(status);
    }
}
