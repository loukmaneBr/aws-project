package com.aulara.organization.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Reads course-service's authoritative distinct active-student count for an org (Phase 18), for
 * reconciliation. Best-effort: if course-service is unreachable, returns empty and reconciliation
 * simply skips that org tonight — the counter stays as it is and next run tries again. Nothing about
 * usage counting is ever allowed to fail a real operation.
 */
@Component
public class CourseUsageClient {

    private static final Logger log = LoggerFactory.getLogger(CourseUsageClient.class);

    private final RestClient client;

    public CourseUsageClient(@LoadBalanced RestClient.Builder builder,
                             @Value("${aulara.clients.course-service.base-url:http://course-service}") String baseUrl,
                             @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                             @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public OptionalLong activeStudentCount(Long organizationId) {
        try {
            Map<?, ?> body = client.get()
                    .uri("/api/internal/orgs/{orgId}/active-students/count", organizationId)
                    .retrieve().body(Map.class);
            if (body != null && body.get("count") instanceof Number n) {
                return OptionalLong.of(n.longValue());
            }
        } catch (RuntimeException ex) {
            log.warn("usage reconciliation: could not read authoritative count for org {}: {}",
                    organizationId, ex.toString());
        }
        return OptionalLong.empty();
    }
}
