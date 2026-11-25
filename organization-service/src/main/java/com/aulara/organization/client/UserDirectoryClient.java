package com.aulara.organization.client;

import com.aulara.organization.dto.response.PlatformConsoleDtos.OwnerInfo;
import com.aulara.organization.dto.response.PlatformConsoleDtos.UserCounts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Head counts and the owner of a school, read from user-service's internal stats surface for the platform console.
 * Purely informative: an unreachable user-service degrades the console (counts show as unknown) and never fails
 * a request.
 */
@Component
public class UserDirectoryClient {

    private static final Logger log = LoggerFactory.getLogger(UserDirectoryClient.class);

    private final RestClient client;

    public UserDirectoryClient(@LoadBalanced RestClient.Builder builder,
                               @Value("${aulara.clients.user-service.base-url:http://user-service}") String baseUrl,
                               @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                               @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    /** Head counts of every school, by organization id; empty when user-service is unavailable. */
    public Map<Long, UserCounts> countsByOrganization() {
        try {
            Map<Long, UserCounts> body = client.get().uri("/internal/stats/by-org").retrieve()
                    .body(new ParameterizedTypeReference<Map<Long, UserCounts>>() { });
            return body == null ? Map.of() : body;
        } catch (RuntimeException ex) {
            log.warn("platform console: user counts unavailable: {}", ex.toString());
            return Map.of();
        }
    }

    /** One school's head counts (a school reading its own usage); empty when unknown or user-service is unreachable. */
    public Optional<UserCounts> countsOf(long organizationId) {
        try {
            Map<Long, UserCounts> body = client.get()
                    .uri(b -> b.path("/internal/stats/by-org").queryParam("organizationId", organizationId).build())
                    .retrieve().body(new ParameterizedTypeReference<Map<Long, UserCounts>>() { });
            return body == null ? Optional.empty() : Optional.ofNullable(body.get(organizationId));
        } catch (RuntimeException ex) {
            log.warn("user counts of org {} unavailable: {}", organizationId, ex.toString());
            return Optional.empty();
        }
    }

    /** The school's owner (its first active OWNER, else any OWNER); empty when unknown or unreachable. */
    public Optional<OwnerInfo> ownerOf(long organizationId) {
        try {
            return Optional.ofNullable(client.get()
                    .uri(b -> b.path("/internal/stats/owner").queryParam("organizationId", organizationId).build())
                    .retrieve().body(OwnerInfo.class));
        } catch (RuntimeException ex) {
            log.warn("platform console: owner of org {} unavailable: {}", organizationId, ex.toString());
            return Optional.empty();
        }
    }
}
