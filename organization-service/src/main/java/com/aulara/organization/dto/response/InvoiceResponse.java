package com.aulara.organization.dto.response;

import com.aulara.organization.domain.entity.Invoice;
import com.aulara.organization.domain.enums.InvoiceStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** A record of what a centre was billed. Aulara executes no payments — PAID means a human confirmed it. */
public record InvoiceResponse(
        Long id,
        Long organizationId,
        LocalDate periodStart,
        LocalDate periodEnd,
        BigDecimal listAmount,
        BigDecimal discountAmount,
        String discountReason,
        BigDecimal amount,
        String currency,
        InvoiceStatus status,
        LocalDateTime issuedAt,
        LocalDateTime paidAt,
        String notes,
        String voidReason
) {
    public static InvoiceResponse of(Invoice i) {
        return new InvoiceResponse(i.getId(), i.getOrganizationId(), i.getPeriodStart(), i.getPeriodEnd(),
                i.getListAmount(), i.getDiscountAmount(), i.getDiscountReason(),
                i.getAmount(), i.getCurrency(), i.getStatus(), i.getIssuedAt(), i.getPaidAt(),
                i.getNotes(), i.getVoidReason());
    }
}
