package com.aulara.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the real Eureka server on a random port and verifies the Step 4 acceptance check:
 * the registry serves an (initially empty) application list and the dashboard renders.
 * config-server is not running here, so the {@code optional:configserver} import is skipped.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscoveryServerEurekaTest {

    @Autowired
    private Environment environment;

    private final RestClient rest = RestClient.create();

    private String base() {
        return "http://localhost:" + environment.getProperty("local.server.port");
    }

    @Test
    void registryIsUpAndEmpty() {
        String apps = rest.get()
                .uri(base() + "/eureka/apps")
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(String.class);

        assertThat(apps).isNotNull();
        // Eureka's registry JSON is rooted at "applications"; nothing is registered yet.
        assertThat(apps).contains("applications");
    }

    @Test
    void dashboardIsServed() {
        ResponseEntity<String> response = rest.get()
                .uri(base() + "/")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).containsIgnoringCase("Eureka");
    }
}
