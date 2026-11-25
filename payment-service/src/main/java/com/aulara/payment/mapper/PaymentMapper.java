package com.aulara.payment.mapper;

import com.aulara.payment.domain.entity.Payment;
import com.aulara.payment.dto.response.PaymentResponse;

public final class PaymentMapper {

    private PaymentMapper() {
    }

    public static PaymentResponse toResponse(Payment p) {
        return new PaymentResponse(p.getId(), p.getSubscriptionId(), p.getStudentId(), p.getAmount(),
                p.getMethod(), p.getPaidAt(), p.getRecordedByUserId(), p.getUpdatedAt());
    }
}
