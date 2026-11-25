package com.aulara.payment.dto.response;

import java.math.BigDecimal;

/** The Payments screen's summary strip: total collected in a month + payment count. */
public record PaymentSummaryResponse(String month, BigDecimal totalCollected, long paymentCount) {
}
