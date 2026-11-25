package com.aulara.subscription.controller;

import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.security.Capability;
import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Role;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.dto.request.CreateSubscriptionRequest;
import com.aulara.subscription.dto.request.PlanRequestCreateRequest;
import com.aulara.subscription.dto.response.EntitlementResponse;
import com.aulara.subscription.dto.response.PageResponse;
import com.aulara.subscription.dto.response.RenewalRequestResponse;
import com.aulara.subscription.dto.response.SubscriptionResponse;
import com.aulara.subscription.dto.response.SubscriptionStatsResponse;

import java.util.List;
import com.aulara.subscription.service.SubscriptionService;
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

@RestController
@RequestMapping("/api/subscriptions")
public class SubscriptionController {

    private final SubscriptionService service;
    private final CapabilityGuard capabilityGuard;

    public SubscriptionController(SubscriptionService service, CapabilityGuard capabilityGuard) {
        this.service = service;
        this.capabilityGuard = capabilityGuard;
    }

    @PostMapping
    public ResponseEntity<SubscriptionResponse> create(@Valid @RequestBody CreateSubscriptionRequest request) {
        capabilityGuard.require(Capability.MANAGE_SUBSCRIPTIONS);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping("/stats")
    public SubscriptionStatsResponse stats() {
        capabilityGuard.require(Capability.RUN_REPORTS);
        return service.stats();
    }

    @GetMapping
    public PageResponse<SubscriptionResponse> list(@RequestParam(required = false) SubscriptionStatus status,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size,
                                                   @RequestParam(required = false)
                                                   @org.springframework.format.annotation.DateTimeFormat(
                                                           iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                                                   java.time.LocalDateTime updatedAfter) {
        CurrentUserContext.requireAdmin();
        return service.list(status, page, size, updatedAfter);
    }

    /** Scoped in the service; also serves headerless internal calls (session-service's gate). */
    @GetMapping("/{id}")
    public SubscriptionResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    /** The student's current plan — the activity check session-service consumes. */
    @GetMapping("/student/{studentId}")
    public SubscriptionResponse currentOf(@PathVariable Long studentId) {
        return service.currentOf(studentId);
    }

    /**
     * Batch entitlement snapshot for a roster (Phase C, D3): each listed student's plan status on one
     * course — NONE / ACTIVE / EXPIRING_SOON / EXPIRED. An internal contract for course-service's roster
     * badge, scoped to the caller's org (forwarded {@code X-Org-Id}); headerless like the other
     * service-to-service reads. The literal {@code /entitlements} segment routes here, not to {@code /{id}}.
     */
    @GetMapping("/entitlements")
    public List<EntitlementResponse> entitlements(@RequestParam Long courseId,
                                                  @RequestParam List<Long> studentIds) {
        // A service-to-service contract (course-service's roster badges, headerless): an end user, whom the gateway
        // always stamps with an identity, must not read other families' plan status through it.
        if (CurrentUserContext.get() != null) {
            throw new com.aulara.common.exception.ForbiddenException("This endpoint is for internal services only");
        }
        return service.entitlements(courseId, studentIds);
    }

    /**
     * Renew: an operator with MANAGE_SUBSCRIPTIONS (admins implicitly, or a delegated branch manager /
     * front-desk) acts immediately (new row); PARENT (guardian) / STUDENT (self) create an approval-gated
     * renewal request — "the center will confirm shortly" (202). With the capability model off the operator
     * path is admin-only, exactly as before.
     */
    @PostMapping("/{id}/renew")
    public ResponseEntity<?> renew(@PathVariable Long id) {
        CurrentUser me = CurrentUserContext.require();
        if (me.role() == Role.PARENT || me.role() == Role.STUDENT) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.requestRenewal(id, me));
        }
        capabilityGuard.require(Capability.MANAGE_SUBSCRIPTIONS);
        return ResponseEntity.ok(service.renewNow(id));
    }

    /**
     * A family's approval-gated FIRST-plan ask for a course with no subscription yet (202). Admins have
     * no need for this queue — they create plans directly via {@code POST /api/subscriptions}.
     */
    @PostMapping("/plan-requests")
    public ResponseEntity<RenewalRequestResponse> requestPlan(@Valid @RequestBody PlanRequestCreateRequest request) {
        CurrentUser me = CurrentUserContext.require();
        return switch (me.role()) {
            case PARENT, STUDENT -> ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(service.requestFirstPlan(request.studentId(), request.courseId(), me));
            default -> throw new ForbiddenException("Only a student or guardian may request a plan");
        };
    }
}
