package com.aulara.organization.audit;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * A request-scoped scratch pad a platform service uses to tell the audit interceptor what really happened
 * ("status TRIAL -> SUSPENDED") and which school it happened to; the interceptor only knows the URL. Silent no-ops
 * outside a web request (jobs, tests that call services directly).
 */
public final class PlatformAuditNotes {

    static final String SUMMARY = PlatformAuditNotes.class.getName() + ".summary";
    static final String ORG_ID = PlatformAuditNotes.class.getName() + ".orgId";
    static final String ORG_SLUG = PlatformAuditNotes.class.getName() + ".orgSlug";

    private PlatformAuditNotes() {
    }

    /** Appends to the summary line of the audit entry for the current request. */
    public static void note(String text) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null || text == null) {
            return;
        }
        Object previous = attributes.getAttribute(SUMMARY, RequestAttributes.SCOPE_REQUEST);
        attributes.setAttribute(SUMMARY, previous == null ? text : previous + "; " + text,
                RequestAttributes.SCOPE_REQUEST);
    }

    /** Names the school the request acted on (needed when the id is not in the URL, e.g. create). */
    public static void organization(Long organizationId, String slug) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
        attributes.setAttribute(ORG_ID, organizationId, RequestAttributes.SCOPE_REQUEST);
        attributes.setAttribute(ORG_SLUG, slug, RequestAttributes.SCOPE_REQUEST);
    }
}
