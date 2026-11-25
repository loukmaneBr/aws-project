package com.aulara.session.config;

import com.aulara.common.security.TenantForwardingInterceptor;
import com.aulara.session.client.CourseClient;
import com.aulara.session.client.SubscriptionClient;
import com.aulara.session.client.UserClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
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
    public CourseClient courseClient(@LoadBalanced RestClient.Builder builder,
                                     @Value("${aulara.clients.course-service.base-url:http://course-service}") String baseUrl,
                                     @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                     @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        return proxy(builder, baseUrl, connectTimeoutMs, readTimeoutMs, CourseClient.class);
    }

    @Bean
    public UserClient userClient(@LoadBalanced RestClient.Builder builder,
                                 @Value("${aulara.clients.user-service.base-url:http://user-service}") String baseUrl,
                                 @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                 @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        return proxy(builder, baseUrl, connectTimeoutMs, readTimeoutMs, UserClient.class);
    }

    @Bean
    public SubscriptionClient subscriptionClient(@LoadBalanced RestClient.Builder builder,
                                                 @Value("${aulara.clients.subscription-service.base-url:http://subscription-service}") String baseUrl,
                                                 @Value("${aulara.clients.connect-timeout-ms:2000}") long connectTimeoutMs,
                                                 @Value("${aulara.clients.read-timeout-ms:3000}") long readTimeoutMs) {
        return proxy(builder, baseUrl, connectTimeoutMs, readTimeoutMs, SubscriptionClient.class);
    }

    private <T> T proxy(RestClient.Builder builder, String baseUrl,
                        long connectTimeoutMs, long readTimeoutMs, Class<T> type) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        // Every client here reads tenant data (courses, users, plans): forward the caller's tenant, or the callee
        // falls back to organization #1.
        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory)
                .requestInterceptor(new TenantForwardingInterceptor())
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build().createClient(type);
    }
}
