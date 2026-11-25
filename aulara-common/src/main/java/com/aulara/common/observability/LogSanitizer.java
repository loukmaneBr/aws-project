package com.aulara.common.observability;

/**
 * Masks personal data before it reaches a log line (BUILD_PLAN_V3 Phase 27 PII discipline). Structured
 * JSON logs are shipped to a collector and retained; an email address or a token sitting in a log is a
 * data-protection leak that outlives the request. Log the masked form — enough to correlate a report
 * ("the mail to j***@… bounced"), never enough to identify or reuse.
 */
public final class LogSanitizer {

    private LogSanitizer() {
    }

    /** {@code jane@example.com} → {@code j***@example.com}: keeps the domain (for triage), hides the local part. */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "<none>";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***"; // not an address shape — reveal nothing
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    /**
     * Shows only the first few characters of a secret/token so it can be tied to an event without ever
     * logging a usable value. Refresh/reset/JWT tokens must go through this if they are logged at all.
     */
    public static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return "<none>";
        }
        int keep = Math.min(4, token.length());
        return token.substring(0, keep) + "***";
    }
}
