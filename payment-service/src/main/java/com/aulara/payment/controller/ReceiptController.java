package com.aulara.payment.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.client.DomainGateway;
import com.aulara.payment.domain.entity.Receipt;
import com.aulara.payment.dto.request.IssueReceiptRequest;
import com.aulara.payment.dto.response.ReceiptResponse;
import com.aulara.payment.service.ReceiptService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receipts (Phase 20). Staff who record payments ({@code RECORD_PAYMENT}) issue on demand; the print
 * payload is readable by the issuing side (staff holding {@code RECORD_PAYMENT} or {@code VIEW_FINANCE},
 * and admins — every staff-level role while the capability model is off) and by the paying family (a
 * guardian on the student's recipient list, or the adult student) — the same family scoping as the balance
 * view. A receipt is immutable, so the payload is identical on every read.
 */
@RestController
@RequestMapping("/api/receipts")
public class ReceiptController {

    private final ReceiptService receipts;
    private final DomainGateway domain;
    private final CapabilityGuard capabilityGuard;

    public ReceiptController(ReceiptService receipts, DomainGateway domain, CapabilityGuard capabilityGuard) {
        this.receipts = receipts;
        this.domain = domain;
        this.capabilityGuard = capabilityGuard;
    }

    /** Issue (or return the existing) receipt for a payment — whoever may record one. Idempotent. */
    @PostMapping
    public ResponseEntity<ReceiptResponse> issue(@Valid @RequestBody IssueReceiptRequest request) {
        capabilityGuard.requireStaffOr(Capability.RECORD_PAYMENT);
        return ResponseEntity.status(HttpStatus.CREATED).body(receipts.issueForPayment(request.paymentId()));
    }

    @GetMapping("/{id}")
    public ReceiptResponse get(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        Receipt receipt = receipts.requireReceipt(id);
        if (!capabilityGuard.isStaffWith(Capability.RECORD_PAYMENT, Capability.VIEW_FINANCE)
                && !mayViewFamily(me, receipt.getStudentId())) {
            throw new ForbiddenException("You may only view your own family's receipts");
        }
        return receipts.toResponse(receipt);
    }

    private boolean mayViewFamily(CurrentUser me, Long studentId) {
        if (me.userId() != null && me.userId().equals(studentId)) {
            return true;
        }
        return domain.recipientsOf(studentId).contains(me.userId());
    }
}
