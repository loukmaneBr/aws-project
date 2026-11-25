package com.aulara.organization.controller;

import com.aulara.common.audit.AbstractAuditController;
import com.aulara.common.audit.AuditQuery;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The org's own admin audit trail — status/subscription/invoice ops (Phase 26). OWNER/ORG_ADMIN. */
@RestController
@RequestMapping("/api/organization/audit")
public class OrganizationAuditController extends AbstractAuditController {

    public OrganizationAuditController(AuditQuery audit) {
        super(audit);
    }
}
