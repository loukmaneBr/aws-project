package com.aulara.organization.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Reads each domain service's {@code GET /internal/export} while assembling an org's data bundle
 * (Phase 26). One load-balanced client resolves each service by name. A failure propagates (throws),
 * so a partial bundle is never returned as if it were complete — the whole export fails and the owner
 * can retry.
 */
@Component
public class ExportClient {

    private final RestClient client;

    public ExportClient(@LoadBalanced RestClient.Builder builder,
                        @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                        @Value("${aulara.clients.export-read-timeout-ms:30000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.requestFactory(requestFactory).build();
    }

    /** One service's per-family rows for the org (family name → rows). */
    @SuppressWarnings("unchecked")
    public Map<String, List<Map<String, Object>>> export(String serviceHost, long organizationId) {
        return client.get()
                .uri(b -> b.scheme("http").host(serviceHost).path("/internal/export")
                        .queryParam("organizationId", organizationId).build())
                .retrieve().body(Map.class);
    }
}
