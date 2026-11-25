package com.aulara.notification.dispatch;

/** A rendered, ready-to-send email: the recipient, the subject, and the HTML body. */
public record EmailMessage(String to, String subject, String html) {
}
