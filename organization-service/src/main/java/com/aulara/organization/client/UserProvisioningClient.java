package com.aulara.organization.client;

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
 * Provisions and activates the org owner in user-service during signup (Phase 25) — the trusted,
 * headerless service-to-service surface under {@code /internal/users}. The owner is created INACTIVE
 * at signup and activated when the verification token is redeemed; never-activated owners are purged
 * with their shell org.
 */
@Component
public class UserProvisioningClient {

    private final RestClient client;

    public UserProvisioningClient(@LoadBalanced RestClient.Builder builder,
                                  @Value("${aulara.clients.user-service.base-url:http://user-service}") String baseUrl,
                                  @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                  @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /** Creates the INACTIVE owner account in the new org; returns its user id. */
    public Long provisionOwner(long organizationId, String name, String email, String password) {
        Map<?, ?> body = client.post().uri("/internal/users/provision-owner")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("organizationId", organizationId, "name", name, "email", email, "password", password))
                .retrieve().body(Map.class);
        if (body != null && body.get("userId") instanceof Number n) {
            return n.longValue();
        }
        throw new IllegalStateException("owner provisioning returned no userId");
    }

    /** Enables the owner's login once the org is verified. */
    public void activateOwner(long organizationId, long userId) {
        client.post()
                .uri(b -> b.path("/internal/users/{id}/activate").queryParam("organizationId", organizationId).build(userId))
                .retrieve().toBodilessEntity();
    }

    /** Hard-deletes never-activated owners of a shell org being purged. Best-effort. */
    public void purgePendingOwners(long organizationId) {
        client.delete()
                .uri(b -> b.path("/internal/users/pending").queryParam("organizationId", organizationId).build())
                .retrieve().toBodilessEntity();
    }
}
