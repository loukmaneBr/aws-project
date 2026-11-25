package com.aulara.notification.config;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.common.security.TenantContext;
import com.aulara.notification.client.UserClient;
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

/** Inter-service client wiring (the Step-7 pattern: LB RestClient + explicit timeouts). */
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
        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory)
                .requestInterceptor(orgForwardingInterceptor()).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build().createClient(UserClient.class);
    }

    /**
     * Forwards the current tenant (from the gateway header on a request, or the event envelope in a
     * consumer) as {@code X-Org-Id} on the audience call, so user-service resolves role audiences
     * within the caller's organization — an admin broadcast reaches only its own org (Phase 09).
     */
    private ClientHttpRequestInterceptor orgForwardingInterceptor() {
        return (request, body, execution) -> {
            Long orgId = TenantContext.orgIdOrNull();
            if (orgId != null) {
                request.getHeaders().set(SecurityHeaders.ORG_ID, orgId.toString());
            }
            return execution.execute(request, body);
        };
    }
}
