package com.aulara.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway is the only door a UI has, so every endpoint group the services expose (and docs/FRONTEND_GUIDE.md
 * documents) must be ROUTED to the service that owns it. Four groups were served by their service but missing here and
 * answered 404 through the gateway — among them {@code /api/renewal-requests}, the admin queue that approves a family's
 * plan request. This pins the route table so a group can no longer go missing unnoticed.
 */
class GatewayRouteTableTest {

    /** path prefix → the service that owns it. */
    private static final Map<String, String> EXPECTED = Map.ofEntries(
            Map.entry("/api/platform", "organization-service"),
            Map.entry("/api/organization", "organization-service"),
            Map.entry("/api/signup", "organization-service"),
            Map.entry("/api/public", "organization-service"),
            Map.entry("/api/users", "user-service"),
            Map.entry("/api/courses", "course-service"),
            // The scheduled groups of a course (teacher, capacity, roster) — served by course-service.
            Map.entry("/api/groups", "course-service"),
            Map.entry("/api/students", "course-service"),
            // Course/group audit trail (CourseAuditController) — served by course-service, routed here.
            Map.entry("/api/academic", "course-service"),
            Map.entry("/api/sessions", "session-service"),
            Map.entry("/api/attendance", "session-service"),
            Map.entry("/api/change-requests", "session-service"),
            Map.entry("/api/rooms", "session-service"),
            Map.entry("/api/holidays", "session-service"),
            Map.entry("/api/schedule-templates", "session-service"),
            Map.entry("/api/generation", "session-service"),
            Map.entry("/api/subscriptions", "subscription-service"),
            Map.entry("/api/renewal-requests", "subscription-service"),
            Map.entry("/api/payments", "payment-service"),
            Map.entry("/api/charges", "payment-service"),
            Map.entry("/api/receivables", "payment-service"),
            Map.entry("/api/receipts", "payment-service"),
            Map.entry("/api/finance", "payment-service"),
            Map.entry("/api/notifications", "notification-service"));

    /** route uri (lb://service) → every Path pattern that routes to it. */
    private static Map<String, List<String>> routes() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        Map<String, List<String>> byService = new java.util.HashMap<>();
        for (int i = 0; ; i++) {
            String base = "spring.cloud.gateway.server.webmvc.routes[" + i + "]";
            String uri = props.getProperty(base + ".uri");
            if (uri == null) {
                return byService;
            }
            List<String> paths = new ArrayList<>();
            for (int j = 0; ; j++) {
                String predicate = props.getProperty(base + ".predicates[" + j + "]");
                if (predicate == null) {
                    break;
                }
                if (predicate.startsWith("Path=")) {
                    paths.addAll(List.of(predicate.substring("Path=".length()).split(",")));
                }
            }
            // Routes are overridable per environment (`${GW_URI_X:lb://x-service}`): check the default target.
            String target = uri.replaceFirst("^\\$\\{[^:}]+:(.*)}$", "$1");
            byService.computeIfAbsent(target.replace("lb://", ""), key -> new ArrayList<>()).addAll(paths);
        }
    }

    @Test
    void everyDocumentedEndpointGroupIsRoutedToItsOwningService() {
        Map<String, List<String>> routes = routes();
        EXPECTED.forEach((prefix, service) ->
                assertThat(routes.getOrDefault(service, List.of()))
                        .as("gateway route for %s → %s", prefix, service)
                        .contains(prefix + "/**"));
    }

    @Test
    void noPathIsRoutedToTwoServices() {
        Map<String, String> seen = new java.util.HashMap<>();
        routes().forEach((service, paths) -> paths.forEach(path ->
                assertThat(seen.put(path, service)).as("path %s is routed twice", path).isNull()));
    }
}
