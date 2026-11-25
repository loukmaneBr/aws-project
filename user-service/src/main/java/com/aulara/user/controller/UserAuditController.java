package com.aulara.user.controller;

import com.aulara.common.audit.AbstractAuditController;
import com.aulara.common.audit.AuditQuery;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The org's user-administration audit trail (Phase 26). OWNER/ORG_ADMIN, org-scoped. */
@RestController
@RequestMapping("/api/users/audit")
public class UserAuditController extends AbstractAuditController {

    public UserAuditController(AuditQuery audit) {
        super(audit);
    }
}
