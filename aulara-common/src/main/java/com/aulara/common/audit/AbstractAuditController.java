package com.aulara.common.audit;

import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.TenantContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The uniform audit query surface (Phase 26). A service exposes its own trail by extending this with
 * a {@code @RestController} + {@code @RequestMapping} for its route prefix (e.g. {@code /api/users/audit})
 * — the read is always OWNER/ORG_ADMIN and always organization-scoped to the caller's tenant, so it
 * can never reach another org's rows. There is no cross-service aggregator by design; each service
 * answers for itself.
 */
public abstract class AbstractAuditController {

    private final AuditQuery audit;

    protected AbstractAuditController(AuditQuery audit) {
        this.audit = audit;
    }

    @GetMapping
    public AuditPage list(@RequestParam(name = "entity", required = false) String entityType,
                          @RequestParam(name = "entityId", required = false) String entityId,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        CurrentUserContext.requireAdmin();          // OWNER / ORG_ADMIN only
        long organizationId = TenantContext.require();
        int normalizedPage = Math.max(page, 0);
        return new AuditPage(
                audit.find(organizationId, entityType, entityId, normalizedPage, size),
                audit.count(organizationId, entityType, entityId),
                normalizedPage, size);
    }
}
