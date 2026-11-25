package com.aulara.notification.dispatch;

/**
 * The email-channel port (Phase 24). One concrete adapter talks to the transactional-email provider;
 * the seam keeps the provider swappable (Open Decision 5) and lets tests stub it at the HTTP
 * boundary. A send failure throws {@link EmailSendException} so the dispatch listener's retry/DLQ
 * machinery can act on it.
 */
public interface EmailSender {

    void send(EmailMessage message);
}
