package com.aulara.session.controller;

import com.aulara.common.audit.AbstractAuditController;
import com.aulara.common.audit.AuditQuery;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The org's scheduling audit trail — corrections and substitutions (Phase 26). OWNER/ORG_ADMIN. */
@RestController
@RequestMapping("/api/sessions/audit")
public class SessionAuditController extends AbstractAuditController {

    public SessionAuditController(AuditQuery audit) {
        super(audit);
    }
}
