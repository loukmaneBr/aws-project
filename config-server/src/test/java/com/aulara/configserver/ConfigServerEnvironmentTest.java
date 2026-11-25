package com.aulara.configserver;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the Config Server against the REAL {@code config-repo/} (one level above this module —
 * surefire's working directory is the module root) and verifies the Step 3 acceptance check:
 * {@code GET /user-service/default} returns the merged per-service + shared properties.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.cloud.config.server.native.search-locations=file:../config-repo")
class ConfigServerEnvironmentTest {

    @Autowired
    private Environment environment;

    private final RestClient rest = RestClient.create();

    private String url(String path) {
        return "http://localhost:" + environment.getProperty("local.server.port") + path;
    }

    @Test
    void servesUserServiceConfigForDefaultProfile() {
        String body = rest.get().uri(url("/user-service/default")).retrieve().body(String.class);

        assertThat(body).isNotNull();
        assertThat(body).contains("\"name\":\"user-service\"");
        // From user-service.yml
        assertThat(body).contains("server.port").contains("8081");
        assertThat(body).contains("user_db");
        assertThat(body).contains("aulara.security.jwt.secret");
        // Merged from the shared application.yml
        assertThat(body).contains("management.endpoints.web.exposure.include");
    }

    @Test
    void perServiceFileTakesPrecedenceOverSharedDefaults() {
        String body = rest.get().uri(url("/discovery-server/default")).retrieve().body(String.class);

        assertThat(body).isNotNull();
        // discovery-server.yml source must be listed before the shared application.yml source
        // (first-listed property source wins in Spring Cloud Config's merged output).
        int perService = body.indexOf("discovery-server.yml");
        int shared = body.indexOf("application.yml");
        assertThat(perService).as("discovery-server.yml present").isPositive();
        assertThat(shared).as("shared application.yml present").isPositive();
        assertThat(perService).as("per-service source listed first").isLessThan(shared);
        assertThat(body).contains("eureka.client.register-with-eureka");
    }

    @Test
    void everyConsumerServiceHasAConfigFile() {
        for (String service : new String[]{
                "discovery-server", "api-gateway", "user-service", "course-service",
                "session-service", "subscription-service", "payment-service", "notification-service"}) {
            String body = rest.get().uri(url("/" + service + "/default")).retrieve().body(String.class);
            assertThat(body).as("config for %s", service).contains(service + ".yml");
            assertThat(body).as("port for %s", service).contains("server.port");
        }
    }
}
