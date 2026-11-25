package com.aulara.organization.service;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.organization.domain.entity.Invoice;
import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.domain.enums.BillingInterval;
import com.aulara.organization.repository.InvoiceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Manual invoicing (Phase 17). Every operation here is <b>bookkeeping</b>: Aulara never charges a card,
 * never holds payment credentials, and never moves money. "Paid" means a platform operator confirmed
 * that a bank transfer arrived.
 *
 * <p>The state machine is enforced rather than trusted — an operator cannot mark a draft paid, or void
 * an invoice that was already settled, because those would leave the books telling a story that never
 * happened. Every operation is logged for the audit feed.
 */
@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    private final InvoiceRepository invoices;
    private final SaasSubscriptionService subscriptions;
    private final AuditRecorder audit;

    public InvoiceService(InvoiceRepository invoices, SaasSubscriptionService subscriptions, AuditRecorder audit) {
        this.invoices = invoices;
        this.subscriptions = subscriptions;
        this.audit = audit;
    }

    /** Drafts an invoice with no discount (the renewal job's path). */
    @Transactional
    public Invoice draft(Long organizationId, LocalDate periodStart, LocalDate periodEnd, String notes) {
        return draft(organizationId, periodStart, periodEnd, notes, null, null, null);
    }

    /**
     * Drafts an invoice for a period (Phase J). The list price is an active intro price if one is in
     * force, else the band price for the subscription's cadence (annual/monthly). An optional discount
     * (percent OR fixed) applies on top, with a mandatory reason; the invoice records list, discount,
     * and reason, and its net {@code amount = list - discount}. A discount is audited like a void.
     */
    @Transactional
    public Invoice draft(Long organizationId, LocalDate periodStart, LocalDate periodEnd, String notes,
                         Integer discountPercent, BigDecimal discountAmount, String discountReason) {
        if (periodEnd.isBefore(periodStart)) {
            throw new BadRequestException("periodEnd cannot be before periodStart");
        }
        SaasSubscription subscription = subscriptions.requireByOrganization(organizationId);
        PlanBand band = subscriptions.bandOf(subscription);

        BigDecimal listAmount = listAmountFor(subscription, band, LocalDate.now());
        BigDecimal discount = resolveDiscount(listAmount, discountPercent, discountAmount, discountReason);

        Invoice invoice = invoices.save(new Invoice(organizationId, periodStart, periodEnd,
                listAmount, discount, discount.signum() > 0 ? discountReason : null, band.getCurrency(), notes));
        log.info("invoice {} drafted for org {} period {}..{} list {} discount {} amount {} {}",
                invoice.getId(), organizationId, periodStart, periodEnd,
                listAmount, discount, invoice.getAmount(), invoice.getCurrency());
        if (discount.signum() > 0) {
            audit.recordFor(organizationId, "invoice.discounted", "Invoice", invoice.getId(),
                    "discount " + discount + " " + band.getCurrency() + " on invoice " + invoice.getId()
                            + " (list " + listAmount + ")", discountReason);
        }
        return invoice;
    }

    /** The pre-discount price: an intro price in force, else the band price for the cadence. */
    private static BigDecimal listAmountFor(SaasSubscription subscription, PlanBand band, LocalDate today) {
        if (subscription.getIntroPrice() != null && subscription.getIntroPriceUntil() != null
                && !today.isAfter(subscription.getIntroPriceUntil())) {
            return subscription.getIntroPrice();
        }
        return subscription.getBillingInterval() == BillingInterval.ANNUAL
                ? band.getAnnualPrice() : band.getMonthlyPrice();
    }

    /** Resolves the discount (percent OR fixed), demands a reason for any discount, and caps it at list. */
    private static BigDecimal resolveDiscount(BigDecimal listAmount, Integer discountPercent,
                                              BigDecimal discountAmount, String discountReason) {
        BigDecimal discount = BigDecimal.ZERO;
        if (discountPercent != null && discountPercent > 0) {
            discount = listAmount.multiply(BigDecimal.valueOf(discountPercent))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else if (discountAmount != null && discountAmount.signum() > 0) {
            discount = discountAmount.setScale(2, RoundingMode.HALF_UP);
        }
        if (discount.signum() > 0 && (discountReason == null || discountReason.isBlank())) {
            throw new BadRequestException("A discount requires a reason");
        }
        if (discount.compareTo(listAmount) > 0) {
            throw new BadRequestException("A discount cannot exceed the list amount");
        }
        return discount;
    }

    @Transactional
    public Invoice issue(Long invoiceId) {
        Invoice invoice = require(invoiceId);
        if (!invoice.getStatus().canBeIssued()) {
            throw new ConflictException("Invoice " + invoiceId + " is " + invoice.getStatus()
                    + " and can no longer be issued");
        }
        invoice.issue();
        log.info("invoice {} issued for org {}", invoiceId, invoice.getOrganizationId());
        return invoice;
    }

    /**
     * Records that the money arrived. A settled invoice also returns a past-due tenant to ACTIVE —
     * the one place where bookkeeping feeds back into access.
     */
    @Transactional
    public Invoice markPaid(Long invoiceId) {
        Invoice invoice = require(invoiceId);
        if (!invoice.getStatus().canBePaid()) {
            throw new ConflictException("Invoice " + invoiceId + " is " + invoice.getStatus()
                    + "; only an ISSUED invoice can be marked paid");
        }
        invoice.markPaid();
        log.info("invoice {} marked PAID for org {} ({} {})",
                invoiceId, invoice.getOrganizationId(), invoice.getAmount(), invoice.getCurrency());
        subscriptions.markSettled(invoice.getOrganizationId(), invoice.getPeriodStart(),
                invoice.getPeriodEnd(), "invoice " + invoiceId + " paid");
        return invoice;
    }

    /** Voiding requires a reason: an invoice that disappeared unexplained is an audit hole. */
    @Transactional
    public Invoice voidInvoice(Long invoiceId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BadRequestException("A reason is required to void an invoice");
        }
        Invoice invoice = require(invoiceId);
        if (!invoice.getStatus().canBeVoided()) {
            throw new ConflictException("Invoice " + invoiceId + " is " + invoice.getStatus()
                    + " and cannot be voided; a settled invoice is reversed with a credit note, not an edit");
        }
        invoice.voidInvoice(reason);
        audit.recordFor(invoice.getOrganizationId(), "invoice.voided", "Invoice", invoiceId,
                "voided invoice " + invoiceId + " (" + invoice.getAmount() + " " + invoice.getCurrency() + ")", reason);
        log.info("invoice {} VOIDED for org {}: {}", invoiceId, invoice.getOrganizationId(), reason);
        return invoice;
    }

    @Transactional(readOnly = true)
    public List<Invoice> listFor(Long organizationId) {
        return invoices.findByOrganizationIdOrderByIdDesc(organizationId);
    }

    @Transactional(readOnly = true)
    public Invoice require(Long invoiceId) {
        return invoices.findById(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId));
    }
}
