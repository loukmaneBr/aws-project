package com.aulara.payment.service;

import com.aulara.payment.dto.response.DebtorResponse;
import com.aulara.payment.dto.response.FinanceSummaryResponse;
import com.aulara.payment.dto.response.FinanceSummaryResponse.AgingBuckets;
import com.aulara.payment.dto.response.FinanceSummaryResponse.BranchAmount;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The owner finance aggregates (Phase 20), computed in-service from the ledger — no warehouse. Collected
 * comes from payments by period; outstanding + aging + debtors from live charges − allocations as a
 * current snapshot. All money reconciles to the same invariant the property test guards
 * (outstanding == charges − allocations), so these numbers can never disagree with the ledger.
 *
 * <p>Aggregate query timings are logged — the index signal Phase 30's load pass reads.
 */
@Service
public class FinanceService {

    private static final Logger log = LoggerFactory.getLogger(FinanceService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final PaymentRepository payments;
    private final ChargeRepository charges;
    private final TenantResolver tenant;
    private final OrgTime orgTime;
    private final String currency;

    public FinanceService(PaymentRepository payments, ChargeRepository charges, TenantResolver tenant,
                          OrgTime orgTime, @Value("${aulara.receivables.currency:DZD}") String currency) {
        this.payments = payments;
        this.charges = charges;
        this.tenant = tenant;
        this.orgTime = orgTime;
        this.currency = currency;
    }

    /** Collected in the period (+ by branch) and outstanding now with aging buckets (+ by branch). */
    @Transactional(readOnly = true)
    public FinanceSummaryResponse summary(YearMonth month) {
        long orgId = tenant.orgId();
        YearMonth target = month != null ? month : YearMonth.now();
        LocalDate from = target.atDay(1);
        LocalDate to = target.atEndOfMonth();
        LocalDate today = orgTime.today(orgId);
        long startedNanos = System.nanoTime();

        BigDecimal collected = payments.totalBetween(orgId, from, to);
        List<BranchAmount> collectedByBranch = toBranchAmounts(payments.collectedByBranch(orgId, from, to));

        BigDecimal outstanding = BigDecimal.ZERO;
        BigDecimal bucket0to30 = BigDecimal.ZERO;
        BigDecimal bucket31to60 = BigDecimal.ZERO;
        BigDecimal bucket61plus = BigDecimal.ZERO;
        Map<Long, BigDecimal> outstandingByBranch = new LinkedHashMap<>();
        for (Object[] row : charges.liveChargeLines(orgId)) {
            BigDecimal out = money(row[3]).subtract(money(row[4]));
            if (out.signum() <= 0) {
                continue;
            }
            outstanding = outstanding.add(out);
            long daysPastDue = ChronoUnit.DAYS.between(asLocalDate(row[2]), today);
            if (daysPastDue <= 30) {
                bucket0to30 = bucket0to30.add(out);
            } else if (daysPastDue <= 60) {
                bucket31to60 = bucket31to60.add(out);
            } else {
                bucket61plus = bucket61plus.add(out);
            }
            outstandingByBranch.merge(asLong(row[1]), out, BigDecimal::add);
        }

        log.info("finance summary org={} period={} collected={} outstanding={} ({} ms)",
                orgId, target, collected, outstanding, (System.nanoTime() - startedNanos) / 1_000_000);
        return new FinanceSummaryResponse(target.toString(), currency, collected, collectedByBranch,
                outstanding, new AgingBuckets(bucket0to30, bucket31to60, bucket61plus),
                fromMap(outstandingByBranch));
    }

    /** Students who owe, most-owed first, optionally scoped to one branch and a minimum balance. */
    @Transactional(readOnly = true)
    public PageResponse<DebtorResponse> debtors(Long branchId, BigDecimal minOutstanding, int page, int size) {
        long orgId = tenant.orgId();
        long startedNanos = System.nanoTime();
        Map<Long, BigDecimal> byStudent = new LinkedHashMap<>();
        for (Object[] row : charges.liveChargeLines(orgId)) {
            if (branchId != null && !branchId.equals(asLong(row[1]))) {
                continue;
            }
            BigDecimal out = money(row[3]).subtract(money(row[4]));
            if (out.signum() > 0) {
                byStudent.merge(asLong(row[0]), out, BigDecimal::add);
            }
        }
        BigDecimal min = minOutstanding != null ? minOutstanding : BigDecimal.ZERO;
        List<DebtorResponse> all = byStudent.entrySet().stream()
                .filter(e -> e.getValue().compareTo(min) >= 0)
                .map(e -> new DebtorResponse(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(DebtorResponse::outstanding).reversed())
                .toList();

        int pageSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int pageNumber = Math.max(page, 0);
        int fromIndex = Math.min(pageNumber * pageSize, all.size());
        int toIndex = Math.min(fromIndex + pageSize, all.size());
        int totalPages = (int) Math.ceil((double) all.size() / pageSize);
        log.info("finance debtors org={} branch={} -> {} debtors ({} ms)",
                orgId, branchId, all.size(), (System.nanoTime() - startedNanos) / 1_000_000);
        return new PageResponse<>(all.subList(fromIndex, toIndex), pageNumber, pageSize, all.size(), totalPages);
    }

    private List<BranchAmount> toBranchAmounts(List<Object[]> rows) {
        List<BranchAmount> out = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            out.add(new BranchAmount(asLong(row[0]), money(row[1])));
        }
        return out;
    }

    private static List<BranchAmount> fromMap(Map<Long, BigDecimal> byBranch) {
        List<BranchAmount> out = new ArrayList<>(byBranch.size());
        byBranch.forEach((branchId, amount) -> out.add(new BranchAmount(branchId, amount)));
        return out;
    }

    private static Long asLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static BigDecimal money(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal bd ? bd : new BigDecimal(value.toString());
    }

    private static LocalDate asLocalDate(Object value) {
        if (value instanceof LocalDate d) {
            return d;
        }
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        return LocalDate.parse(value.toString());
    }
}
