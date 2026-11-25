package com.aulara.configserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.config.server.EnableConfigServer;

/**
 * Centralized configuration source for every other Aulara service (blueprint §5.1).
 *
 * <p>Default profile serves the mono-repo's {@code config-repo/} directory (native backend);
 * the {@code git} profile switches to a Git-backed source for production. Must be the first
 * service started in any environment.
 */
@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ConfigServerApplication.class, args);
    }
}