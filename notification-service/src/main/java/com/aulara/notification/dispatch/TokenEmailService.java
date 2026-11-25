package com.aulara.notification.dispatch;

import com.aulara.notification.service.OrgDirectory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Transactional token emails (Phase 24) — the library capability Phase 25 signup and password reset
 * (R1-A) call. Unlike bell notifications these have no persisted row and no queue: they are
 * interactive (the user is waiting), so they render the FR template and send synchronously, letting
 * a failure surface to the caller. Same renderer, same provider adapter — one email machinery.
 */
@Service
@ConditionalOnProperty(name = "aulara.email.enabled", havingValue = "true")
public class TokenEmailService {

    private final EmailTemplateRenderer renderer;
    private final EmailSender emailSender;
    private final OrgDirectory orgs;

    public TokenEmailService(EmailTemplateRenderer renderer, EmailSender emailSender, OrgDirectory orgs) {
        this.renderer = renderer;
        this.emailSender = emailSender;
        this.orgs = orgs;
    }

    public void sendVerification(String toEmail, long organizationId, String link) {
        emailSender.send(renderer.forVerification(toEmail, orgs.nameOf(organizationId), link));
    }

    /** The school may already be purged (a rejected signup), so the caller passes its name. */
    public void sendSignupDecision(String toEmail, String orgName, boolean approved, String note, String link) {
        emailSender.send(renderer.forSignupDecision(toEmail, orgName, approved, note, link));
    }

    public void sendPasswordReset(String toEmail, long organizationId, String link) {
        emailSender.send(renderer.forPasswordReset(toEmail, orgs.nameOf(organizationId), link));
    }
}
