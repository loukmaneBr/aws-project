package com.aulara.user.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

/**
 * Reads a school's plan limits from organization-service's internal entitlement endpoint. Best-effort: an unknown
 * school or an unreachable organization-service yields "no limit known", so callers fail open instead of blocking
 * a school over a lookup problem.
 */
@Component
public class OrgEntitlementClient {

    private static final Logger log = LoggerFactory.getLogger(OrgEntitlementClient.class);

    /** The subset of the response this service needs. */
    public record Entitlements(Long organizationId, String bandCode, Integer maxActiveStudents,
                               Integer maxActiveTeachers, String status) {
    }

    private final RestClient client;

    public OrgEntitlementClient(@LoadBalanced RestClient.Builder builder,
                                @Value("${aulara.clients.organization-service.base-url:http://organization-service}") String baseUrl,
                                @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public Optional<Entitlements> fetch(long organizationId) {
        try {
            return Optional.ofNullable(client.get().uri("/internal/orgs/{id}/entitlements", organizationId)
                    .retrieve().body(Entitlements.class));
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn("entitlements of org {} unavailable (failing open): {}", organizationId, ex.toString());
            return Optional.empty();
        }
    }
}
