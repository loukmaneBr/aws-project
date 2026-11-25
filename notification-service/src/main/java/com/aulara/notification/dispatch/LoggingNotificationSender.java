package com.aulara.notification.dispatch;

import com.aulara.notification.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The retained dev/test channel (Phase 24): logs what would be sent instead of calling a provider.
 * Active when {@code aulara.email.enabled} is false or unset — the safe default, so local runs and
 * the test suite never reach out to a real email provider. Turning the flag on swaps in
 * {@link PipelineNotificationSender} (real async email) via the mutually-exclusive conditions.
 */
@Component
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public void dispatch(Notification notification, boolean pushEnabled, boolean emailEnabled) {
        if (!pushEnabled && !emailEnabled) {
            log.info("dispatch suppressed by preferences for user {} — [{}] {}",
                    notification.getRecipientUserId(), notification.getType(), notification.getTitle());
            return;
        }
        log.info("DISPATCH (log mode) to user {} via [{}{}] — [{}] {}: {}",
                notification.getRecipientUserId(),
                pushEnabled ? "push" : "",
                emailEnabled ? (pushEnabled ? "+email" : "email") : "",
                notification.getType(), notification.getTitle(), notification.getMessage());
    }
}
