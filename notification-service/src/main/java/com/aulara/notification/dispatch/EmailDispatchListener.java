package com.aulara.notification.dispatch;

import com.aulara.notification.client.UserDirectory;
import com.aulara.notification.config.EmailConfig;
import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.SendStatus;
import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.SendState;
import com.aulara.notification.repository.NotificationRepository;
import com.aulara.notification.service.OrgDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Drains the internal email queue: reload the row, resolve the recipient's address and the org name,
 * render the FR template, send via the provider adapter, and stamp the outcome on the row —
 * PENDING → SENT, or FAILED with the reason. A missing address is a visible SKIPPED, not a silent
 * drop. A send failure rethrows so the container's retry runs; on exhaustion the message dead-letters
 * to the shared DLQ (the queue carries the DLX args) — the undeliverable audit — while the bell,
 * already persisted, is untouched throughout.
 */
@Component
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "true")
public class EmailDispatchListener {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatchListener.class);

    private final NotificationRepository notifications;
    private final UserDirectory users;
    private final OrgDirectory orgs;
    private final EmailTemplateRenderer renderer;
    private final EmailSender emailSender;

    public EmailDispatchListener(NotificationRepository notifications, UserDirectory users, OrgDirectory orgs,
                                 EmailTemplateRenderer renderer, EmailSender emailSender) {
        this.notifications = notifications;
        this.users = users;
        this.orgs = orgs;
        this.renderer = renderer;
        this.emailSender = emailSender;
    }

    @RabbitListener(queues = EmailConfig.EMAIL_DISPATCH_QUEUE)
    public void handle(EmailDispatchTask task) {
        Notification notification = notifications.findById(task.notificationId()).orElse(null);
        if (notification == null) {
            log.warn("email task for unknown notification {} — dropping", task.notificationId());
            return;
        }

        SendStatus email = notification.sendStatusFor(Channel.EMAIL);
        if (email == null) {
            email = SendStatus.pending(Channel.EMAIL);
            notification.recordSendStatus(email);
        }
        if (email.getState() == SendState.SENT) {
            return; // idempotent: a redelivery after a successful send never re-emails
        }

        Optional<String> address = users.emailOf(notification.getRecipientUserId());
        if (address.isEmpty()) {
            email.markSkipped("recipient has no email address");
            notifications.save(notification);
            log.info("email SKIPPED — notification {} recipient {} has no address",
                    notification.getId(), notification.getRecipientUserId());
            return;
        }

        email.incrementAttempt();
        String orgName = orgs.nameOf(notification.getOrganizationId());
        EmailMessage message = renderer.forNotification(address.get(), orgName,
                notification.getType(), notification.getTitle(), notification.getMessage());
        try {
            emailSender.send(message);
            email.markSent();
            notifications.save(notification);
        } catch (RuntimeException ex) {
            email.markFailed(ex.getMessage());
            notifications.save(notification); // persist the failed attempt before the retry/DLQ path
            throw ex;
        }
    }
}
