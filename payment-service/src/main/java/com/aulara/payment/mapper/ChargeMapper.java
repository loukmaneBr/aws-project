package com.aulara.payment.mapper;

import com.aulara.payment.domain.entity.Charge;
import com.aulara.payment.domain.entity.PaymentAllocation;
import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.dto.response.AllocationResponse;
import com.aulara.payment.dto.response.ChargeResponse;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class ChargeMapper {

    private ChargeMapper() {
    }

    /** Full staff view. {@code covered} is the net money allocated to the charge; status is derived from it. */
    public static ChargeResponse toResponse(Charge c, BigDecimal covered, LocalDate today) {
        BigDecimal cov = covered != null ? covered : BigDecimal.ZERO;
        ChargeStatus status = c.statusGiven(cov, today);
        BigDecimal outstanding = c.isVoided()
                ? BigDecimal.ZERO
                : c.payable().subtract(cov).max(BigDecimal.ZERO);
        return new ChargeResponse(c.getId(), c.getStudentId(), c.getType(),
                c.getAmount(), c.getDiscountAmount(), c.getDiscountReason(), c.payable(),
                c.getCurrency(), c.getDueDate(), status, cov, outstanding,
                c.isVoided(), c.getVoidReason(), c.getInstallmentPlanId(), c.getInstallmentNumber(),
                c.getCreatedByUserId(), c.getCreatedAt(), c.getUpdatedAt(), c.getVersion());
    }

    public static AllocationResponse toAllocation(PaymentAllocation a) {
        return new AllocationResponse(a.getId(), a.getPaymentId(), a.getChargeId(), a.getAmount(),
                a.getReversesAllocationId(), a.getCreatedAt());
    }
}
