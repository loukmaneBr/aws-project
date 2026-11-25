package com.aulara.discovery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

/**
 * Eureka service registry (blueprint §5.2). Every other service registers here under its logical
 * {@code spring.application.name}; the gateway resolves {@code lb://service-name} routes through it.
 * A registry does not register with, or fetch from, itself.
 */
@SpringBootApplication
@EnableEurekaServer
public class DiscoveryServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(DiscoveryServerApplication.class, args);
    }
}