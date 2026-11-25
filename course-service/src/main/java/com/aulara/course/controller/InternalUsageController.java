package com.aulara.course.controller;

import com.aulara.course.service.EnrollmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Internal, service-to-service surface (Phase 18). organization-service's nightly reconciliation calls
 * this to read the authoritative distinct active-student count for an org and heal its usage replica.
 *
 * <p>Under {@code /api/internal/**}, which the gateway does not route — so it is reachable only within
 * the cluster (via Eureka load-balancing), never from a client. The org is a path parameter, not the
 * tenant context, because the caller is a job acting across organizations, not a user acting within one.
 */
@RestController
@RequestMapping("/api/internal")
public class InternalUsageController {

    private final EnrollmentService enrollments;

    public InternalUsageController(EnrollmentService enrollments) {
        this.enrollments = enrollments;
    }

    @GetMapping("/orgs/{orgId}/active-students/count")
    public Map<String, Long> activeStudentCount(@PathVariable Long orgId) {
        return Map.of("count", enrollments.activeStudentCount(orgId));
    }
}
