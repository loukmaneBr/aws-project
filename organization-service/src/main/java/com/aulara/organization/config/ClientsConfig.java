package com.aulara.organization.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

/**
 * Inter-service HTTP wiring (Phase 18). organization-service began calling course-service here, for
 * usage reconciliation. Same split as the other services: an unqualified primary builder for Spring
 * Cloud's own transport, and a @LoadBalanced one our client asks for by name.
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
