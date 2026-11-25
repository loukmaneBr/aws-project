package com.aulara.payment.service;

import com.aulara.payment.domain.entity.Charge;
import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.dto.response.ChargeResponse;
import com.aulara.payment.dto.response.DebtorResponse;
import com.aulara.payment.dto.response.FamilyBalanceResponse;
import com.aulara.payment.dto.response.StudentBalanceResponse;
import com.aulara.payment.mapper.ChargeMapper;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.PaymentAllocationRepository;
import com.aulara.payment.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Derives balances from the ledger (Phase 19) — the {@code statusFor} discipline applied to money.
 * Nothing here is stored; every number is (charges − allocations) computed at read time, so a balance
 * can never disagree with the rows that define it. Two audiences, two shapes: the staff
 * {@link StudentBalanceResponse} sees the full internal picture; the {@link FamilyBalanceResponse} is a
 * strict subset with no discounts, reasons, or voided history.
 */
@Service
public class BalanceService {

    private final ChargeRepository charges;
    private final PaymentAllocationRepository allocations;
    private final PaymentRepository payments;
    private final OrgTime orgTime;
    private final String defaultCurrency;

    public BalanceService(ChargeRepository charges, PaymentAllocationRepository allocations,
                          PaymentRepository payments, OrgTime orgTime,
                          @Value("${aulara.receivables.currency:DZD}") String defaultCurrency) {
        this.charges = charges;
        this.allocations = allocations;
        this.payments = payments;
        this.orgTime = orgTime;
        this.defaultCurrency = defaultCurrency;
    }

    /** The full staff-facing balance, including voided charges as history (excluded from the totals). */
    @Transactional(readOnly = true)
    public StudentBalanceResponse balanceOf(long orgId, Long studentId) {
        List<Charge> all = charges.findByOrganizationIdAndStudentIdOrderByDueDateAscIdAsc(orgId, studentId);
        Map<Long, BigDecimal> coveredByCharge = coveredByCharge(orgId, all);
        LocalDate today = orgTime.today(orgId);

        List<ChargeResponse> lines = new ArrayList<>(all.size());
        BigDecimal totalPayable = BigDecimal.ZERO;
        BigDecimal outstanding = BigDecimal.ZERO;
        for (Charge c : all) {
            BigDecimal covered = coveredByCharge.getOrDefault(c.getId(), BigDecimal.ZERO);
            ChargeResponse line = ChargeMapper.toResponse(c, covered, today);
            lines.add(line);
            if (!c.isVoided()) {
                totalPayable = totalPayable.add(c.payable());
                outstanding = outstanding.add(line.outstanding());
            }
        }
        // paid + outstanding == payable by construction (allocations never over-cover), so derive paid
        // from the identity rather than re-summing — the two can never disagree.
        BigDecimal totalPaid = totalPayable.subtract(outstanding);
        BigDecimal credit = creditOnAccount(orgId, studentId);
        BigDecimal net = outstanding.subtract(credit);
        String currency = all.isEmpty() ? defaultCurrency : all.get(0).getCurrency();
        return new StudentBalanceResponse(studentId, currency, totalPayable, totalPaid, outstanding, credit, net, lines);
    }

    /** The parent-visible subset: live charges only, net amounts only, no reasons and no void history. */
    @Transactional(readOnly = true)
    public FamilyBalanceResponse familyBalanceOf(long orgId, Long studentId) {
        List<Charge> live = charges.findByOrganizationIdAndStudentIdAndVoidedFalseOrderByDueDateAscIdAsc(
                orgId, studentId);
        Map<Long, BigDecimal> coveredByCharge = coveredByCharge(orgId, live);
        LocalDate today = orgTime.today(orgId);

        List<FamilyBalanceResponse.Item> items = new ArrayList<>(live.size());
        BigDecimal totalOutstanding = BigDecimal.ZERO;
        for (Charge c : live) {
            BigDecimal covered = coveredByCharge.getOrDefault(c.getId(), BigDecimal.ZERO);
            ChargeStatus status = c.statusGiven(covered, today);
            BigDecimal out = c.payable().subtract(covered).max(BigDecimal.ZERO);
            totalOutstanding = totalOutstanding.add(out);
            items.add(new FamilyBalanceResponse.Item(c.getType(), c.payable(), c.getDueDate(), status, out));
        }
        BigDecimal credit = creditOnAccount(orgId, studentId);
        String currency = live.isEmpty() ? defaultCurrency : live.get(0).getCurrency();
        return new FamilyBalanceResponse(studentId, currency, totalOutstanding, credit, items);
    }

    /** Students who owe, most-owed first (the "Monday" feed; aging buckets arrive in Phase 20). */
    @Transactional(readOnly = true)
    public List<DebtorResponse> debtors(long orgId) {
        Map<Long, BigDecimal> payable = toStudentMap(charges.payableByStudent(orgId));
        Map<Long, BigDecimal> covered = toStudentMap(allocations.coveredByStudent(orgId));
        List<DebtorResponse> debtors = new ArrayList<>();
        payable.forEach((studentId, pay) -> {
            BigDecimal out = pay.subtract(covered.getOrDefault(studentId, BigDecimal.ZERO));
            if (out.signum() > 0) {
                debtors.add(new DebtorResponse(studentId, out));
            }
        });
        debtors.sort(Comparator.comparing(DebtorResponse::outstanding).reversed());
        return debtors;
    }

    /**
     * Credit-on-account: money a student has paid (through the receivables flow — legacy rows excluded)
     * that isn't applied to any charge. Never negative — the per-payment guard keeps drawn ≤ paid.
     */
    private BigDecimal creditOnAccount(long orgId, Long studentId) {
        BigDecimal paid = payments.nonLegacyPaidByStudent(orgId, studentId);
        BigDecimal drawn = allocations.allocatedFromStudentPayments(orgId, studentId);
        return paid.subtract(drawn).max(BigDecimal.ZERO);
    }

    private Map<Long, BigDecimal> coveredByCharge(long orgId, List<Charge> charges) {
        if (charges.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = charges.stream().map(Charge::getId).toList();
        Map<Long, BigDecimal> map = new HashMap<>();
        for (Object[] row : allocations.coveredByChargeIds(orgId, ids)) {
            map.put(((Number) row[0]).longValue(), toBigDecimal(row[1]));
        }
        return map;
    }

    private static Map<Long, BigDecimal> toStudentMap(List<Object[]> rows) {
        Map<Long, BigDecimal> map = new HashMap<>();
        for (Object[] row : rows) {
            map.put(((Number) row[0]).longValue(), toBigDecimal(row[1]));
        }
        return map;
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        return new BigDecimal(value.toString());
    }
}
