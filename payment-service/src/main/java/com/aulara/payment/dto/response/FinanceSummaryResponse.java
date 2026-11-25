package com.aulara.payment.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * The owner's "Monday screen" (Phase 20): what came in this period and what is still owed, derived from
 * the ledger in-service. {@code collected} is money received in the period (from payments);
 * {@code outstanding} + {@code aging} are a current snapshot (from live charges − allocations). The
 * by-branch splits use the recorded-at branch; a {@code null} branch id is the "unassigned" bucket.
 */
public record FinanceSummaryResponse(
        String period,
        String currency,
        BigDecimal collected,
        List<BranchAmount> collectedByBranch,
        BigDecimal outstanding,
        AgingBuckets aging,
        List<BranchAmount> outstandingByBranch
) {
    public record BranchAmount(Long branchId, BigDecimal amount) {
    }

    /** Outstanding split by days past due (negative = not yet due, folded into the first bucket). */
    public record AgingBuckets(BigDecimal days0to30, BigDecimal days31to60, BigDecimal days61plus) {
    }
}
