package com.aulara.payment.controller;

import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.dto.response.DebtorResponse;
import com.aulara.payment.dto.response.FinanceSummaryResponse;
import com.aulara.payment.dto.response.PageResponse;
import com.aulara.payment.service.FinanceService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * The owner finance surface (Phase 20) — the "Monday screen". The {@code summary} (org-wide collected +
 * outstanding) is an owner/admin overview; the {@code debtors} feed is available to staff who hold
 * {@code VIEW_FINANCE} (every staff-level role while the capability model is off), who work it at the
 * desk. A branch-limited summary for a branch manager is a separate, later piece of work.
 */
@RestController
@RequestMapping("/api/finance")
public class FinanceController {

    private final FinanceService finance;
    private final CapabilityGuard capabilityGuard;

    public FinanceController(FinanceService finance, CapabilityGuard capabilityGuard) {
        this.finance = finance;
        this.capabilityGuard = capabilityGuard;
    }

    @GetMapping("/summary")
    public FinanceSummaryResponse summary(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth period) {
        CurrentUserContext.requireAdmin();
        return finance.summary(period);
    }

    @GetMapping("/debtors")
    public PageResponse<DebtorResponse> debtors(@RequestParam(required = false) Long branchId,
                                                @RequestParam(required = false) BigDecimal minOutstanding,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        capabilityGuard.requireStaffOr(Capability.VIEW_FINANCE);
        return finance.debtors(branchId, minOutstanding, page, size);
    }
}
