package com.aulara.payment.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.dto.request.AllocateRequest;
import com.aulara.payment.dto.request.CreateChargeRequest;
import com.aulara.payment.dto.request.CreateInstallmentPlanRequest;
import com.aulara.payment.dto.request.VoidChargeRequest;
import com.aulara.payment.dto.response.AllocationResponse;
import com.aulara.payment.dto.response.ChargeResponse;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.service.AllocationService;
import com.aulara.payment.service.ChargeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The receivables write surface (Phase 19). The finance role matrix is the strictest in the system: staff
 * may issue charges ({@code RECORD_PAYMENT}) and read them ({@code VIEW_FINANCE}) — with the capability
 * model off that is every staff-level role, as it always was — but only <b>ORG_ADMIN and above</b> may void
 * a charge or override an allocation, the two operations that rewrite settled money.
 */
@RestController
@RequestMapping("/api/charges")
public class ChargeController {

    private final ChargeService charges;
    private final AllocationService allocation;
    private final CapabilityGuard capabilityGuard;

    public ChargeController(ChargeService charges, AllocationService allocation, CapabilityGuard capabilityGuard) {
        this.charges = charges;
        this.allocation = allocation;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<ChargeResponse> create(@Valid @RequestBody CreateChargeRequest request) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.requireStaffOr(Capability.RECORD_PAYMENT);
        return ResponseEntity.status(HttpStatus.CREATED).body(charges.createCharge(request, me.userId()));
    }

    @PostMapping("/installment-plan")
    public ResponseEntity<List<ChargeResponse>> createPlan(@Valid @RequestBody CreateInstallmentPlanRequest request) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.requireStaffOr(Capability.RECORD_PAYMENT);
        return ResponseEntity.status(HttpStatus.CREATED).body(charges.createInstallmentPlan(request, me.userId()));
    }

    @GetMapping
    public PageResponse<ChargeResponse> list(@RequestParam(required = false) Long studentId,
                                             @RequestParam(required = false) ChargeStatus status,
                                             @RequestParam(required = false) Boolean overdue,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        capabilityGuard.requireStaffOr(Capability.VIEW_FINANCE);
        return charges.listCharges(studentId, status, overdue, page, size);
    }

    @GetMapping("/{id}")
    public ChargeResponse get(@PathVariable Long id) {
        capabilityGuard.requireStaffOr(Capability.VIEW_FINANCE);
        return charges.getCharge(id);
    }

    /** Void as a compensating entry — ORG_ADMIN and above only. */
    @PostMapping("/{id}/void")
    public ChargeResponse voidCharge(@PathVariable Long id, @Valid @RequestBody VoidChargeRequest request) {
        CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireAdmin();
        return charges.voidCharge(id, request.reason(), me.userId());
    }

    /** Manual allocation override — ORG_ADMIN and above only. */
    @PostMapping("/{id}/allocations")
    public ResponseEntity<AllocationResponse> allocate(@PathVariable Long id,
                                                       @Valid @RequestBody AllocateRequest request) {
        CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireAdmin();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(allocation.allocateManually(id, request.paymentId(), request.amount(), me.userId()));
    }
}
