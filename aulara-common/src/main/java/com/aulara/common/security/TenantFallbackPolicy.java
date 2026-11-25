package com.aulara.common.security;

import com.aulara.common.exception.ForbiddenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

/**
 * M1: the fail-closed policy for resolving a tenant when none is in scope. Historically a request or
 * event without an organization fell back to the default org (#1), which quietly operated on another
 * tenant's real data. The gateway now makes the org claim mandatory, so on the request path this
 * fallback is already unreachable in production — this makes that explicit and extends it to the
 * event-consumer paths:
 * <ul>
 *   <li>an explicit org (request {@code X-Org-Id} / an event's {@code organizationId}) is always used;</li>
 *   <li>otherwise, under an explicit {@code dev}/{@code test} profile the default org is returned (so
 *       local runs and the test harness, which omit the org, behave as before);</li>
 *   <li>otherwise (prod/staging/unknown profile) it <b>fails closed</b> — a request is rejected and an
 *       event handler throws, dead-lettering the org-less message instead of writing it to org #1.</li>
 * </ul>
 * One bean, registered by {@code AularaSecurityAutoConfiguration}, used by every service's
 * {@code TenantResolver} and its single-org event consumers.
 */
public class TenantFallbackPolicy {

    private static final Logger log = LoggerFactory.getLogger(TenantFallbackPolicy.class);

    private final boolean relaxed;
    private final long defaultOrgId;

    public TenantFallbackPolicy(Environment environment, long defaultOrgId) {
        this.relaxed = SafetyProfiles.isRelaxed(environment);
        this.defaultOrgId = defaultOrgId;
        if (relaxed) {
            log.info("tenant fallback: a missing org resolves to the default org #{} (dev/test profile)",
                    defaultOrgId);
        }
    }

    /**
     * @param explicit the org already in scope ({@code TenantContext} / an event's {@code organizationId}),
     *                 or {@code null} when none is present
     * @return {@code explicit} when present; else the default org under dev/test; else fails closed
     * @throws ForbiddenException when no org is present and no dev/test profile is active
     */
    public long resolve(Long explicit) {
        if (explicit != null) {
            return explicit;
        }
        if (relaxed) {
            return defaultOrgId;
        }
        throw new ForbiddenException("No organization in scope; refusing the default-org fallback "
                + "outside an explicit dev/test profile");
    }
}
