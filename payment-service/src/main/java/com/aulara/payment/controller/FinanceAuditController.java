package com.aulara.payment.controller;

import com.aulara.common.audit.AbstractAuditController;
import com.aulara.common.audit.AuditQuery;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The org's finance audit trail — voids and allocation overrides (Phase 26). OWNER/ORG_ADMIN. */
@RestController
@RequestMapping("/api/finance/audit")
public class FinanceAuditController extends AbstractAuditController {

    public FinanceAuditController(AuditQuery audit) {
        super(audit);
    }
}
