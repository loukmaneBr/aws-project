package com.aulara.organization.controller;

import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.dto.request.AssignBandRequest;
import com.aulara.organization.dto.request.DraftInvoiceRequest;
import com.aulara.organization.dto.request.ReasonRequest;
import com.aulara.organization.dto.request.SetIntervalRequest;
import com.aulara.organization.dto.request.SetIntroPriceRequest;
import com.aulara.organization.dto.response.InvoiceResponse;
import com.aulara.organization.dto.response.SaasSubscriptionResponse;
import com.aulara.organization.service.InvoiceService;
import com.aulara.organization.service.SaasSubscriptionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The platform operator's commercial console (Phase 17) — API-only by decision; curl and scripts are
 * an acceptable UI for an audience of one.
 *
 * <p>Guarded wholesale by {@code PlatformAuthFilter}: everything under {@code /api/platform/**}
 * requires the PLATFORM_ADMIN role, and no tenant token can reach it.
 *
 * <p><b>No endpoint here executes a payment.</b> Invoices are records; "mark paid" states that money
 * arrived by some other means.
 */
@RestController
@RequestMapping("/api/platform/organizations/{organizationId}")
public class PlatformCommercialController {

    private final SaasSubscriptionService subscriptions;
    private final InvoiceService invoices;

    public PlatformCommercialController(SaasSubscriptionService subscriptions, InvoiceService invoices) {
        this.subscriptions = subscriptions;
        this.invoices = invoices;
    }

    // ------------------------------------------------------------ subscription

    @GetMapping("/subscription")
    public SaasSubscriptionResponse subscription(@PathVariable Long organizationId) {
        SaasSubscription subscription = subscriptions.requireByOrganization(organizationId);
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    @PutMapping("/subscription/band")
    public SaasSubscriptionResponse assignBand(@PathVariable Long organizationId,
                                               @Valid @RequestBody AssignBandRequest request) {
        SaasSubscription subscription = subscriptions.assignBand(organizationId, request.bandCode());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    /** Sets the billing cadence (Phase G) — ANNUAL by default; MONTHLY on request. Next draft/renewal only. */
    @PutMapping("/subscription/interval")
    public SaasSubscriptionResponse setInterval(@PathVariable Long organizationId,
                                                @Valid @RequestBody SetIntervalRequest request) {
        SaasSubscription subscription = subscriptions.setInterval(organizationId, request.interval());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    /** Grants an introductory price used by invoicing until the given date (Phase J). Reason is audited. */
    @PostMapping("/subscription/intro-price")
    public SaasSubscriptionResponse setIntroPrice(@PathVariable Long organizationId,
                                                  @Valid @RequestBody SetIntroPriceRequest request) {
        SaasSubscription subscription = subscriptions.setIntroPrice(organizationId, request.price(),
                request.until(), request.reason());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    /** The only path to SUSPENDED — deliberately a person's decision, with a reason on the record. */
    @PostMapping("/subscription/suspend")
    public SaasSubscriptionResponse suspend(@PathVariable Long organizationId,
                                            @Valid @RequestBody ReasonRequest request) {
        SaasSubscription subscription = subscriptions.suspend(organizationId, request.reason());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    @PostMapping("/subscription/restore")
    public SaasSubscriptionResponse restore(@PathVariable Long organizationId,
                                            @RequestBody(required = false) ReasonRequest request) {
        SaasSubscription subscription = subscriptions.restore(organizationId,
                request != null ? request.reason() : null);
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    @PostMapping("/subscription/cancel")
    public SaasSubscriptionResponse cancel(@PathVariable Long organizationId,
                                           @Valid @RequestBody ReasonRequest request) {
        SaasSubscription subscription = subscriptions.cancel(organizationId, request.reason());
        return SaasSubscriptionResponse.of(subscription, subscriptions.bandOf(subscription));
    }

    // ---------------------------------------------------------------- invoices

    @GetMapping("/invoices")
    public List<InvoiceResponse> listInvoices(@PathVariable Long organizationId) {
        return invoices.listFor(organizationId).stream().map(InvoiceResponse::of).toList();
    }

    @PostMapping("/invoices")
    public InvoiceResponse draftInvoice(@PathVariable Long organizationId,
                                        @Valid @RequestBody DraftInvoiceRequest request) {
        return InvoiceResponse.of(invoices.draft(organizationId, request.periodStart(), request.periodEnd(),
                request.notes(), request.discountPercent(), request.discountAmount(), request.discountReason()));
    }

    @PostMapping("/invoices/{invoiceId}/issue")
    public InvoiceResponse issueInvoice(@PathVariable Long organizationId, @PathVariable Long invoiceId) {
        return InvoiceResponse.of(invoices.issue(invoiceId));
    }

    /** Records that money arrived out-of-band; a past-due tenant becomes ACTIVE again. */
    @PostMapping("/invoices/{invoiceId}/pay")
    public InvoiceResponse markInvoicePaid(@PathVariable Long organizationId, @PathVariable Long invoiceId) {
        return InvoiceResponse.of(invoices.markPaid(invoiceId));
    }

    @PostMapping("/invoices/{invoiceId}/void")
    public InvoiceResponse voidInvoice(@PathVariable Long organizationId, @PathVariable Long invoiceId,
                                       @Valid @RequestBody ReasonRequest request) {
        return InvoiceResponse.of(invoices.voidInvoice(invoiceId, request.reason()));
    }
}
