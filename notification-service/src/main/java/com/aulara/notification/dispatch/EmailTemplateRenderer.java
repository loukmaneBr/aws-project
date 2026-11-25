package com.aulara.notification.dispatch;

import com.aulara.notification.domain.enums.NotificationType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.Locale;

/**
 * Renders outbound email from externalized FR-first content (Phase 24). One layout wraps every
 * message; the org display name sits in the header; per-type subject prefixes come from the bundle.
 * All interpolated values are HTML-escaped (§924 template-injection prevention). AR/EN are a matter
 * of adding {@code email-templates_<locale>.properties} — the seam is here, the content is deferred.
 */
@Component
public class EmailTemplateRenderer {

    private static final Locale FR = Locale.FRENCH;

    private final ResourceBundleMessageSource messages;
    private final Locale locale;

    /**
     * The outbound email language is a platform-wide config choice: {@code aulara.email.locale}
     * (env {@code EMAIL_LOCALE}) selects {@code fr} / {@code en} / {@code ar}, matching the shipped
     * bundles. Defaults to French (the original content); FR stays the message-source fallback for any
     * key a chosen bundle might be missing.
     */
    public EmailTemplateRenderer(@Value("${aulara.email.locale:fr}") String localeTag) {
        this.locale = Locale.forLanguageTag(localeTag == null || localeTag.isBlank() ? "fr" : localeTag);
        this.messages = new ResourceBundleMessageSource();
        this.messages.setBasename("email-templates");
        this.messages.setDefaultEncoding("UTF-8");
        this.messages.setDefaultLocale(FR);
        this.messages.setFallbackToSystemLocale(false);
    }

    /** A bell notification, rendered as an email: prefixed subject + the message in the org layout. */
    public EmailMessage forNotification(String toEmail, String orgName, NotificationType type,
                                        String title, String message) {
        String prefix = messages.getMessage("email.subject.prefix." + type.name(), null, "", locale);
        String subject = (prefix == null || prefix.isBlank() ? "" : prefix + " ") + title;
        String body = "<p>" + esc(message == null ? "" : message) + "</p>";
        return new EmailMessage(toEmail, subject, layout(orgName, body, null, null));
    }

    /** Email-verification (token link) — the library capability Phase 25 signup calls. */
    public EmailMessage forVerification(String toEmail, String orgName, String link) {
        String subject = msg("email.verification.subject", orgName);
        String body = "<p>" + esc(msg("email.verification.body", orgName)) + "</p>";
        return new EmailMessage(toEmail, subject,
                layout(orgName, body, msg("email.verification.cta", orgName), link));
    }

    /** Password-reset (token link) — the same machinery (R1-A). */
    public EmailMessage forPasswordReset(String toEmail, String orgName, String link) {
        String subject = msg("email.passwordReset.subject", orgName);
        String body = "<p>" + esc(msg("email.passwordReset.body", orgName)) + "</p>";
        return new EmailMessage(toEmail, subject,
                layout(orgName, body, msg("email.passwordReset.cta", orgName), link));
    }

    /** The platform's decision on a new school's signup: an approval with a sign-in link, or a rejection with the reason. */
    public EmailMessage forSignupDecision(String toEmail, String orgName, boolean approved, String note, String link) {
        if (approved) {
            String body = "<p>" + esc(msg("email.signupApproved.body", orgName)) + "</p>";
            return new EmailMessage(toEmail, msg("email.signupApproved.subject", orgName),
                    layout(orgName, body, msg("email.signupApproved.cta", orgName), link));
        }
        String reason = note == null || note.isBlank() ? ""
                : "<p><strong>" + esc(msg("email.signupRejected.reason", orgName)) + "</strong> " + esc(note) + "</p>";
        String body = "<p>" + esc(msg("email.signupRejected.body", orgName)) + "</p>" + reason;
        return new EmailMessage(toEmail, msg("email.signupRejected.subject", orgName),
                layout(orgName, body, null, null));
    }

    private String msg(String key, String orgArg) {
        return messages.getMessage(key, new Object[]{orgArg}, key, locale);
    }

    /** HTML-escape for the UTF-8 body context — special chars neutralized, accented FR text kept literal. */
    private static String esc(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8");
    }

    /**
     * The shared layout: org header, greeting, the body block, an optional CTA button, and the FR
     * footer naming the sending org. {@code orgName}/{@code ctaLink} are escaped for the HTML context.
     */
    private String layout(String orgName, String bodyHtml, String ctaLabel, String ctaLink) {
        boolean rtl = "ar".equals(locale.getLanguage());
        String safeOrg = esc(orgName);
        String greeting = msg("email.greeting", orgName);
        String footer = msg("email.footer", orgName);
        String footerReason = msg("email.footer.reason", orgName);

        StringBuilder html = new StringBuilder();
        html.append("<div dir=\"").append(rtl ? "rtl" : "ltr")
                .append("\" style=\"font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:0 auto;"
                        + "color:#1a1a1a;line-height:1.5;text-align:").append(rtl ? "right" : "left").append(";\">");
        html.append("<h2 style=\"margin:0 0 16px;font-size:18px;\">").append(safeOrg).append("</h2>");
        html.append("<p style=\"margin:0 0 12px;\">").append(esc(greeting)).append("</p>");
        html.append(bodyHtml);
        if (ctaLabel != null && ctaLink != null && !ctaLink.isBlank()) {
            html.append("<p style=\"margin:20px 0;\"><a href=\"").append(esc(ctaLink))
                    .append("\" style=\"background:#2f6fed;color:#ffffff;padding:10px 18px;border-radius:6px;"
                            + "text-decoration:none;display:inline-block;\">")
                    .append(esc(ctaLabel)).append("</a></p>");
        }
        html.append("<hr style=\"border:none;border-top:1px solid #e5e5e5;margin:24px 0 12px;\"/>");
        html.append("<p style=\"color:#888;font-size:12px;margin:0;\">")
                .append(esc(footer)).append("<br/>")
                .append(esc(footerReason)).append("</p>");
        html.append("</div>");
        return html.toString();
    }
}
