package com.aulara.organization.client;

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
 * Sends the signup verification email via notification-service's Phase 24 capability
 * ({@code /internal/email/verification}). Best-effort: a delivery failure is logged and swallowed —
 * the signup itself has already committed, and the owner can trigger a resend. The verification token
 * is minted and stored regardless.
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

    /** Best-effort like the verification mail: the decision itself is already committed. */
    public void sendSignupDecision(String email, String organizationName, boolean approved, String note, String link) {
        try {
            java.util.Map<String, Object> body = new java.util.HashMap<>();
            body.put("email", email);
            body.put("organizationName", organizationName);
            body.put("approved", approved);
            body.put("note", note);
            body.put("link", link);
            client.post().uri("/internal/email/signup-decision")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException ex) {
            log.warn("signup decision email failed for {} ({}): {}", organizationName, approved ? "approved" : "rejected",
                    ex.toString());
        }
    }

    public void sendVerification(String email, long organizationId, String link) {
        try {
            client.post().uri("/internal/email/verification")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", email, "organizationId", organizationId, "link", link))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException ex) {
            log.warn("verification email dispatch failed for org {} (token stored; resend available): {}",
                    organizationId, ex.toString());
        }
    }
}
