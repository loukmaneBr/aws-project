package com.aulara.organization.controller;

import com.aulara.organization.domain.entity.PlanBand;
import com.aulara.organization.domain.entity.SaasSubscription;
import com.aulara.organization.repository.PlanBandRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A school's plan limits, for services that must enforce them (user-service: the teacher limit). Under
 * {@code /internal}: not routed through the gateway, reachable only inside the trusted network like the other
 * service-to-service reads. A school with no subscription has no limits (404), and callers then fail open.
 */
@RestController
@RequestMapping("/internal/orgs")
public class InternalEntitlementController {

    public record Entitlements(Long organizationId, String bandCode, Integer maxActiveStudents,
                               Integer maxActiveTeachers, String status) {
    }

    private final SaasSubscriptionRepository subscriptions;
    private final PlanBandRepository bands;

    public InternalEntitlementController(SaasSubscriptionRepository subscriptions, PlanBandRepository bands) {
        this.subscriptions = subscriptions;
        this.bands = bands;
    }

    @GetMapping("/{organizationId}/entitlements")
    public ResponseEntity<Entitlements> entitlements(@PathVariable Long organizationId) {
        return subscriptions.findByOrganizationId(organizationId)
                .flatMap(sub -> bands.findById(sub.getBandId()).map(band -> of(sub, band)))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static Entitlements of(SaasSubscription sub, PlanBand band) {
        return new Entitlements(sub.getOrganizationId(), band.getCode(), band.getMaxActiveStudents(),
                band.getMaxActiveTeachers(), sub.getStatus().name());
    }
}
