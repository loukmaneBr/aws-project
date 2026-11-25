package com.aulara.payment.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.payment.client.DomainGateway;
import com.aulara.payment.dto.response.DebtorResponse;
import com.aulara.payment.dto.response.FamilyBalanceResponse;
import com.aulara.payment.dto.response.StudentBalanceResponse;
import com.aulara.payment.service.BalanceService;
import com.aulara.payment.service.TenantResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The derived-balance read surface (Phase 19). The full {@link StudentBalanceResponse} and the debtors
 * feed are for staff who hold {@code VIEW_FINANCE} (every staff-level role while the capability model is
 * off). The {@link FamilyBalanceResponse} is the one endpoint a family may reach — scoped so a parent (or
 * an adult student) sees only their own, and only the reason-free subset.
 */
@RestController
@RequestMapping("/api/receivables")
public class ReceivablesController {

    private final BalanceService balances;
    private final DomainGateway domain;
    private final TenantResolver tenant;
    private final CapabilityGuard capabilityGuard;

    public ReceivablesController(BalanceService balances, DomainGateway domain, TenantResolver tenant,
                                 CapabilityGuard capabilityGuard) {
        this.balances = balances;
        this.domain = domain;
        this.tenant = tenant;
        this.capabilityGuard = capabilityGuard;
    }

    @GetMapping("/students/{studentId}/balance")
    public StudentBalanceResponse balance(@PathVariable Long studentId) {
        capabilityGuard.requireStaffOr(Capability.VIEW_FINANCE);
        return balances.balanceOf(tenant.orgId(), studentId);
    }

    @GetMapping("/students/{studentId}/family-balance")
    public FamilyBalanceResponse familyBalance(@PathVariable Long studentId) {
        CurrentUser me = CurrentUserContext.require();
        if (!capabilityGuard.isStaffWith(Capability.VIEW_FINANCE) && !mayViewFamily(me, studentId)) {
            throw new ForbiddenException("You may only view your own family's balance");
        }
        return balances.familyBalanceOf(tenant.orgId(), studentId);
    }

    @GetMapping("/debtors")
    public List<DebtorResponse> debtors() {
        capabilityGuard.requireStaffOr(Capability.VIEW_FINANCE);
        return balances.debtors(tenant.orgId());
    }

    /** The adult student themselves, or a guardian on the student's recipient list, may view the family balance. */
    private boolean mayViewFamily(CurrentUser me, Long studentId) {
        if (me.userId() != null && me.userId().equals(studentId)) {
            return true;
        }
        return domain.recipientsOf(studentId).contains(me.userId());
    }
}
