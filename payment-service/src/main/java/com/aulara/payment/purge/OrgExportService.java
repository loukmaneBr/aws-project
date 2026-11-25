package com.aulara.payment.purge;

import com.aulara.common.export.OrgExport;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/** Per-tenant export from payment_db (Phase 26): the money ledger and the finance audit trail. */
@Service
public class OrgExportService {

    static final Map<String, String> FAMILIES = Map.ofEntries(
            Map.entry("charges", "charges"),
            Map.entry("payments", "payments"),
            Map.entry("payment_allocations", "payment_allocations"),
            Map.entry("installment_plans", "installment_plans"),
            Map.entry("receipts", "receipts"),
            Map.entry("receipt_counters", "receipt_counters"),
            Map.entry("audit_log", "audit_log"));

    private final OrgExport export;

    public OrgExportService(DataSource dataSource) {
        this.export = new OrgExport(dataSource);
    }

    public Map<String, List<Map<String, Object>>> export(long organizationId) {
        return export.all(organizationId, FAMILIES);
    }
}
