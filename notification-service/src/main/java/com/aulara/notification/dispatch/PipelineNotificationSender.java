package com.aulara.notification.dispatch;

import com.aulara.notification.config.EmailConfig;
import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.SendStatus;
import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.SendState;
import com.aulara.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * The real dispatch sender (active when {@code aulara.email.enabled=true}). The in-app bell is
 * already delivered — the row exists — so it records IN_APP as SENT; the email channel is handed to
 * the internal queue as a PENDING task, persisted <em>before</em> enqueue so the row always reflects
 * what was promised. The queue is the buffer: a provider outage never blocks the event consumer that
 * called this (council resilience rule). Push is P2.
 */
@Component
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "true")
public class PipelineNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(PipelineNotificationSender.class);

    private final NotificationRepository notifications;
    private final RabbitTemplate rabbit;

    public PipelineNotificationSender(NotificationRepository notifications, RabbitTemplate rabbit) {
        this.notifications = notifications;
        this.rabbit = rabbit;
    }

    @Override
    public void dispatch(Notification notification, boolean pushEnabled, boolean emailEnabled) {
        notification.recordSendStatus(new SendStatus(Channel.IN_APP, SendState.SENT));
        if (emailEnabled) {
            notification.recordSendStatus(SendStatus.pending(Channel.EMAIL));
        }
        notifications.save(notification);

        if (emailEnabled) {
            rabbit.convertAndSend(EmailConfig.EMAIL_DISPATCH_QUEUE, new EmailDispatchTask(notification.getId()));
        }
        if (pushEnabled) {
            log.debug("push channel is not yet wired (P2) — notification {}", notification.getId());
        }
    }
}
