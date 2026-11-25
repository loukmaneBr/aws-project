package com.aulara.subscription.controller;

import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.subscription.domain.enums.RenewalStatus;
import com.aulara.subscription.dto.request.ApprovePlanRequest;
import com.aulara.subscription.dto.response.RenewalRequestResponse;
import com.aulara.subscription.dto.response.SubscriptionResponse;
import com.aulara.subscription.service.SubscriptionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Admin review queue for parent/student renewal and first-plan requests. */
@RestController
@RequestMapping("/api/renewal-requests")
public class RenewalRequestController {

    private final SubscriptionService service;

    public RenewalRequestController(SubscriptionService service) {
        this.service = service;
    }

    @GetMapping
    public List<RenewalRequestResponse> list(@RequestParam(required = false) RenewalStatus status) {
        CurrentUserContext.requireAdmin();
        return service.listRenewalRequests(status);
    }

    /**
     * Approve a queued ask. A renewal needs no body (the plan is cloned); a first-plan request needs
     * {@link ApprovePlanRequest} — the admin's terms for the new subscription.
     */
    @PostMapping("/{id}/approve")
    public SubscriptionResponse approve(@PathVariable Long id,
                                        @Valid @RequestBody(required = false) ApprovePlanRequest details) {
        CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireAdmin();
        return service.approveRenewal(id, me.userId(), details);
    }

    @PostMapping("/{id}/reject")
    public RenewalRequestResponse reject(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        CurrentUserContext.requireAdmin();
        return service.rejectRenewal(id, me.userId());
    }
}
