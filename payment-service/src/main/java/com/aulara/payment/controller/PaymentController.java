package com.aulara.payment.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.dto.request.RecordPaymentRequest;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.dto.response.PaymentResponse;
import com.aulara.payment.dto.response.PaymentSummaryResponse;
import com.aulara.payment.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;

/** Every endpoint is ADMIN-only (spec §2): payments are back-office record keeping. */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService service;
    private final CapabilityGuard capabilityGuard;

    public PaymentController(PaymentService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> record(@Valid @RequestBody RecordPaymentRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CurrentUser me = CurrentUserContext.require();
        capabilityGuard.require(Capability.RECORD_PAYMENT); // Phase K: delegable to front-desk; else admin-only
        return ResponseEntity.status(HttpStatus.CREATED).body(service.record(request, me.userId(), idempotencyKey));
    }

    @GetMapping("/summary")
    public PaymentSummaryResponse summary(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        capabilityGuard.require(Capability.VIEW_FINANCE);
        return service.summary(month);
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@PathVariable Long id) {
        capabilityGuard.require(Capability.VIEW_FINANCE);
        return service.get(id);
    }

    @GetMapping
    public PageResponse<PaymentResponse> list(@RequestParam(required = false) Long studentId,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                                              java.time.LocalDateTime updatedAfter) {
        capabilityGuard.require(Capability.VIEW_FINANCE);
        return service.list(studentId, from, to, page, size, updatedAfter);
    }
}
