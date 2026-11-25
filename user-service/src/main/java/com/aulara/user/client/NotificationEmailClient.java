package com.aulara.user.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/**
 * Sends password-reset emails via notification-service's Phase 24 capability
 * ({@code /internal/email/password-reset}). Best-effort and enumeration-safe: a delivery failure is
 * logged, never surfaced — the caller returns the same neutral response whether or not an email went
 * out, so nothing here can be used to probe which addresses exist.
 */
@Component
public class NotificationEmailClient {

    private static final Logger log = LoggerFactory.getLogger(NotificationEmailClient.class);

    private final RestClient client;

    public NotificationEmailClient(
            @LoadBalanced RestClient.Builder builder,
            @Value("${aulara.clients.notification-service.base-url:http://notification-service}") String baseUrl,
            @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public void sendPasswordReset(String email, long organizationId, String link) {
        try {
            client.post().uri("/internal/email/password-reset")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", email, "organizationId", organizationId, "link", link))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException ex) {
            log.warn("password-reset email dispatch failed for org {}: {}", organizationId, ex.toString());
        }
    }
}
