package com.aulara.payment.purge;

import com.aulara.common.purge.OrgPurge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deletes one organization's entire footprint from payment_db (Phase 26 offboarding purge): the money
 * ledger child → parent (allocations and receipts before charges/payments), then infra. One
 * transaction. Voids/reversals stay coupled to their charges, so purging by org removes them together.
 */
@Service
public class OrgPurgeService {

    private static final Logger log = LoggerFactory.getLogger(OrgPurgeService.class);

    private final OrgPurge purge;

    public OrgPurgeService(DataSource dataSource) {
        this.purge = new OrgPurge(dataSource);
    }

    @Transactional
    public Map<String, Integer> purge(long organizationId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("payment_allocations", purge.deleteBy(organizationId, "payment_allocations", "organization_id"));
        counts.put("receipts", purge.deleteBy(organizationId, "receipts", "organization_id"));
        counts.put("charges", purge.deleteBy(organizationId, "charges", "organization_id"));
        counts.put("installment_plans", purge.deleteBy(organizationId, "installment_plans", "organization_id"));
        counts.put("payments", purge.deleteBy(organizationId, "payments", "organization_id"));
        counts.put("receipt_counters", purge.deleteBy(organizationId, "receipt_counters", "organization_id"));
        counts.put("client_operations", purge.deleteBy(organizationId, "client_operations", "organization_id"));
        // The consumer inbox added with the subscription -> charge coupling (V10): org-tagged rows that would otherwise
        // survive an offboarding (zero residue). subscription-service and the others already purge theirs.
        counts.put("processed_events", purge.deleteBy(organizationId, "processed_events", "organization_id"));
        counts.put("outbox_events", purge.deleteBy(organizationId, "outbox_events", "organization_id"));
        counts.put("audit_log", purge.deleteBy(organizationId, "audit_log", "organization_id"));
        log.info("PURGE org {} payment_db: {}", organizationId, counts);
        return counts;
    }
}
