package com.aulara.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.Arrays;
import java.util.List;

/**
 * Browser access control at the single public entry point (Phase 14).
 *
 * <p>Allowed origins are environment-configured and <b>empty by default</b>: no browser origin can
 * call the API until one is deliberately configured, which is the correct posture while no UI exists.
 * The dev profile supplies the usual localhost origins.
 *
 * <p>Ordering matters: this filter runs ahead of {@code GatewayAuthFilter} because a CORS preflight is
 * an unauthenticated {@code OPTIONS} with no {@code Authorization} header — reaching the auth filter it
 * would be answered with a 401 that the browser reports as an opaque CORS failure. Running first, the
 * preflight is answered (or refused) on its own terms.
 */
@Configuration
public class CorsConfig {

    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilterRegistration(
            @Value("${aulara.cors.allowed-origins:}") String allowedOrigins,
            @Value("${aulara.cors.allowed-methods:GET,POST,PUT,PATCH,DELETE,OPTIONS}") String allowedMethods,
            @Value("${aulara.cors.allowed-headers:Authorization,Content-Type,Idempotency-Key,X-Correlation-Id}")
            String allowedHeaders,
            @Value("${aulara.cors.allow-credentials:false}") boolean allowCredentials,
            @Value("${aulara.cors.max-age-seconds:3600}") long maxAgeSeconds) {

        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(csv(allowedOrigins));
        cors.setAllowedMethods(csv(allowedMethods));
        cors.setAllowedHeaders(csv(allowedHeaders));
        cors.setAllowCredentials(allowCredentials);
        cors.setMaxAge(maxAgeSeconds);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);

        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(new CorsFilter(source));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /**
     * Splits a comma-separated property into a clean list. An unset property must yield an <i>empty</i>
     * list (no origin allowed), not a list holding one empty string — which is what naive binding of a
     * blank default produces, and would be a silently broken allow-list.
     */
    private static List<String> csv(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
