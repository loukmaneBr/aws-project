package com.aulara.course.config;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.common.security.TenantContext;
import com.aulara.common.security.TenantForwardingInterceptor;
import com.aulara.course.client.SubscriptionClient;
import com.aulara.course.client.UserClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * The reusable inter-service client pattern (template for session/subscription/payment):
 * a load-balanced {@link RestClient} (host = Eureka service id) with explicit connect/read
 * timeouts, exposed as a declarative {@code @HttpExchange} interface.
 */
@Configuration
public class ClientsConfig {

    /**
     * Plain builder, marked primary: Spring Cloud's EUREKA transport injects an unqualified
     * RestClient.Builder — handing it the @LoadBalanced one would route registration calls
     * through the load balancer before any registry exists (chicken-and-egg, found in the
     * Step-19 compose run). Our own clients ask for the @LoadBalanced builder explicitly.
     */
    @Bean
    @Primary
    public RestClient.Builder plainRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    public UserClient userClient(@LoadBalanced RestClient.Builder builder,
                                 @Value("${aulara.clients.user-service.base-url:http://user-service}") String baseUrl,
                                 @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                 @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        // Forward the caller's tenant: user-service resolves the lookup in the ORG IT IS GIVEN, and falls back to org #1
        // when none arrives — without this a teacher of any other school was "not found".
        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory)
                .requestInterceptor(new TenantForwardingInterceptor())
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(UserClient.class);
    }

    /**
     * Client to subscription-service for the roster's entitlement badges (Phase C, D3). Unlike the
     * user-service lookups, this read is org-scoped, so the caller's {@code X-Org-Id} is forwarded —
     * subscription-service's tenant resolver would otherwise fall back to the default org for a
     * headerless internal call and leak the wrong tenant's plans.
     */
    @Bean
    public SubscriptionClient subscriptionClient(
            @LoadBalanced RestClient.Builder builder,
            @Value("${aulara.clients.subscription-service.base-url:http://subscription-service}") String baseUrl,
            @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory)
                .requestInterceptor(tenantForwardingInterceptor())
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(SubscriptionClient.class);
    }

    /** Copies the current request's tenant ({@code X-Org-Id}) onto the outbound service-to-service call. */
    private static ClientHttpRequestInterceptor tenantForwardingInterceptor() {
        return (request, body, execution) -> {
            Long orgId = TenantContext.orgIdOrNull();
            if (orgId != null) {
                request.getHeaders().set(SecurityHeaders.ORG_ID, orgId.toString());
            }
            return execution.execute(request, body);
        };
    }
}
