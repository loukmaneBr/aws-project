package com.aulara.notification.domain;

import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.SendState;

import java.time.LocalDateTime;

/**
 * Per-channel delivery status embedded on a {@link Notification} (Phase 24). The in-app bell is the
 * source of truth and is written synchronously; outbound channels (email) are dispatched
 * asynchronously and update their status here as the attempt resolves — {@code attempts} counts the
 * tries, {@code lastError} carries the failure reason, {@code sentAt} stamps a success.
 */
public class SendStatus {

    private Channel channel;
    private SendState state;
    private int attempts;
    private String lastError;
    private LocalDateTime sentAt;
    private LocalDateTime updatedAt;

    protected SendStatus() {
        // for the mapping framework
    }

    public SendStatus(Channel channel, SendState state) {
        this.channel = channel;
        this.state = state;
        this.updatedAt = LocalDateTime.now();
    }

    /** A channel that is queued but not yet attempted. */
    public static SendStatus pending(Channel channel) {
        return new SendStatus(channel, SendState.PENDING);
    }

    public void incrementAttempt() {
        this.attempts++;
        this.updatedAt = LocalDateTime.now();
    }

    public void markSent() {
        this.state = SendState.SENT;
        this.lastError = null;
        this.sentAt = LocalDateTime.now();
        this.updatedAt = this.sentAt;
    }

    public void markFailed(String reason) {
        this.state = SendState.FAILED;
        this.lastError = truncate(reason);
        this.updatedAt = LocalDateTime.now();
    }

    public void markSkipped(String reason) {
        this.state = SendState.SKIPPED;
        this.lastError = truncate(reason);
        this.updatedAt = LocalDateTime.now();
    }

    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() > 500 ? reason.substring(0, 500) : reason;
    }

    public Channel getChannel() {
        return channel;
    }

    public SendState getState() {
        return state;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public LocalDateTime getSentAt() {
        return sentAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
