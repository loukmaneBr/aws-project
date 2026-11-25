package com.aulara.organization.audit;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.domain.entity.PlatformAuditEntry;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.PlatformAuditRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.Set;

/**
 * Records every mutating call on {@code /api/platform/**} in {@code platform_audit_log}, whether it succeeded or was
 * refused, so what the operator does to tenants is accountable without each endpoint remembering to log. The action
 * is the route pattern ("PATCH organizations/{id}/status"); the summary comes from {@link PlatformAuditNotes} plus the
 * HTTP outcome. An audit failure never fails the request it describes.
 */
public class PlatformAuditInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(PlatformAuditInterceptor.class);
    private static final Set<String> MUTATING = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final String PREFIX = "/api/platform/";
    private static final String LOGIN = "/api/platform/login";
    /** The school's slug as it was BEFORE the handler ran — the only record of it once the handler has purged it. */
    private static final String SLUG_BEFORE = PlatformAuditInterceptor.class.getName() + ".slugBefore";

    private final PlatformAuditRepository audit;
    private final OrganizationRepository organizations;

    public PlatformAuditInterceptor(PlatformAuditRepository audit, OrganizationRepository organizations) {
        this.audit = audit;
        this.organizations = organizations;
    }

    private static boolean audited(HttpServletRequest request) {
        String path = request.getRequestURI();
        return MUTATING.contains(request.getMethod()) && path != null && path.startsWith(PREFIX) && !LOGIN.equals(path);
    }

    /** The school a route names in its path ({id} / {organizationId} / {orgId}), when it names one. */
    @SuppressWarnings("unchecked")
    private static Long orgIdOf(HttpServletRequest request, String route) {
        Map<String, String> vars =
                (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars == null || !route.contains("organizations")) {
            return null;
        }
        for (String key : new String[]{"id", "organizationId", "orgId"}) {
            String value = vars.get(key);
            if (value != null && value.matches("\\d+")) {
                return Long.valueOf(value);
            }
        }
        return null;
    }

    private static String routeOf(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern != null ? pattern.toString() : request.getRequestURI();
    }

    /**
     * Remembers the school's slug before the handler runs. A purge deletes the school, so by
     * {@link #afterCompletion} there is nothing left to look the slug up in — and "school purged" with no school named
     * is the one audit entry that must say which.
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        try {
            if (audited(request)) {
                Long id = orgIdOf(request, routeOf(request));
                if (id != null) {
                    organizations.findById(id).ifPresent(o -> request.setAttribute(SLUG_BEFORE, o.getSlug()));
                }
            }
        } catch (RuntimeException e) {
            log.warn("platform audit could not read the school before the call: {}", e.toString());
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        try {
            if (!audited(request)) {
                return;
            }
            String route = routeOf(request);
            String action = request.getMethod() + " " + (route.startsWith(PREFIX) ? route.substring(PREFIX.length()) : route);

            Long orgId = (Long) request.getAttribute(PlatformAuditNotes.ORG_ID);
            String slug = (String) request.getAttribute(PlatformAuditNotes.ORG_SLUG);
            if (orgId == null) {
                orgId = orgIdOf(request, route);
            }
            if (slug == null && orgId != null) {
                // The school as it is now (after a slug change: the new slug); if it no longer exists (a purge), as it was.
                slug = organizations.findById(orgId).map(o -> o.getSlug())
                        .orElseGet(() -> (String) request.getAttribute(SLUG_BEFORE));
            }
            String note = (String) request.getAttribute(PlatformAuditNotes.SUMMARY);
            String outcome = "HTTP " + response.getStatus();
            String actor = request.getHeader(SecurityHeaders.USER_ID);
            audit.save(new PlatformAuditEntry(actor == null || actor.isBlank() ? "platform" : actor, action, orgId,
                    slug, note == null ? outcome : note + " (" + outcome + ")"));
        } catch (RuntimeException e) {
            log.warn("platform audit entry could not be written: {}", e.toString());
        }
    }
}
