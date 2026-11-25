package com.aulara.notification.dispatch;

import com.aulara.notification.domain.Notification;

/**
 * Outbound delivery channel. The MVP ships a logging implementation; Twilio (SMS) and
 * JavaMailSender (email) are the documented production extension points — swap the bean.
 */
public interface NotificationSender {

    void dispatch(Notification notification, boolean pushEnabled, boolean emailEnabled);
}
