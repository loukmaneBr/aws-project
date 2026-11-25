package com.aulara.user.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

/**
 * Inter-service HTTP wiring (Phase 25). user-service began calling notification-service here, to send
 * password-reset emails. An unqualified primary builder for Spring Cloud's own transport, and a
 * {@code @LoadBalanced} one the client asks for by name (mirrors organization-service's split).
 */
@Configuration
public class ClientsConfig {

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
}
