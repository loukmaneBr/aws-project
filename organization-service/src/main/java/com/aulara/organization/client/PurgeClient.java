package com.aulara.organization.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/**
 * Drives each domain service's {@code DELETE /internal/purge} during offboarding (Phase 26). A single
 * load-balanced client resolves each service by name. A failure propagates (throws), so the orchestrator
 * aborts before deleting the org locally and the org stays ARCHIVED for the next run to retry — a purge
 * is never left half-done across services.
 */
@Component
public class PurgeClient {

    private final RestClient client;

    public PurgeClient(@LoadBalanced RestClient.Builder builder,
                       @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                       @Value("${aulara.clients.purge-read-timeout-ms:30000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.requestFactory(requestFactory).build();
    }

    /** Purges the org from one service; returns its per-table counts (for the attestation). */
    public Object purge(String serviceHost, long organizationId) {
        return client.delete()
                .uri(b -> b.scheme("http").host(serviceHost).path("/internal/purge")
                        .queryParam("organizationId", organizationId).build())
                .retrieve().body(Map.class);
    }
}
