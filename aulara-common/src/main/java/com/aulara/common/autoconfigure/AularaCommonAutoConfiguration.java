package com.aulara.common.autoconfigure;

import com.aulara.common.observability.CorrelationIdFilter;
import com.aulara.common.observability.RestClientCorrelationPostProcessor;
import com.aulara.common.security.IdentityFilter;
import com.aulara.common.security.InternalAuthFilter;
import com.aulara.common.security.InternalKeyInterceptor;
import com.aulara.common.security.InternalKeyRestClientPostProcessor;
import com.aulara.common.security.JwtSecretValidator;
import com.aulara.common.security.ProdSafetyValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;

/**
 * Registers shared servlet infrastructure for any servlet-based service that has aulara-common on
 * its classpath. Beans of type {@code jakarta.servlet.Filter} are auto-registered by Spring Boot
 * for all request paths, so neither filter needs explicit wiring in each service:
 * {@link CorrelationIdFilter} (earliest — every log line of the request carries the id) and
 * {@link IdentityFilter} (identity + tenant contexts from the gateway headers).
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AularaCommonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CorrelationIdFilter correlationIdFilter() {
        return new CorrelationIdFilter();
    }

    @Bean
    @ConditionalOnMissingBean
    public IdentityFilter identityFilter(
            @Value("${aulara.gateway.shared-secret:}") String gatewaySecret,
            @Value("${aulara.internal.shared-secret:}") String internalSecret) {
        // H6b: when a gateway secret is configured, identity headers are trusted only on requests proven
        // to come through the gateway (X-Gateway-Key) or from a sibling service (X-Internal-Key). Empty
        // (the default, incl. all tests) keeps the legacy behaviour of trusting the headers unconditionally.
        return new IdentityFilter(gatewaySecret, internalSecret);
    }

    /**
     * H6: fail-closed guard on the {@code /internal/**} service-to-service surface. Inert until a shared
     * secret is configured ({@code aulara.internal.shared-secret} / {@code AULARA_INTERNAL_SHARED_SECRET}),
     * so it ships off and is enabled by setting the secret across every service — no per-service code change.
     */
    @Bean
    @ConditionalOnMissingBean
    public InternalAuthFilter internalAuthFilter(@Value("${aulara.internal.shared-secret:}") String secret,
                                                 ObjectMapper objectMapper) {
        return new InternalAuthFilter(secret, objectMapper);
    }

    /**
     * H6: attaches the shared internal key to every {@code RestClient.Builder} (plain + {@code @LoadBalanced}),
     * the companion to {@link InternalAuthFilter}. Static: bean post-processors must be instantiated early.
     */
    @Bean
    public static BeanPostProcessor internalKeyRestClientPostProcessor(
            @Value("${aulara.internal.shared-secret:}") String secret) {
        return new InternalKeyRestClientPostProcessor(new InternalKeyInterceptor(secret));
    }

    /**
     * SEC-006: fail-fast on an unsafe JWT secret at startup. Only created where a secret is configured
     * (the issuers + the gateway), so services that never touch JWTs are unaffected.
     */
    @Bean
    @ConditionalOnProperty(name = "aulara.security.jwt.secret")
    public JwtSecretValidator jwtSecretValidator(@Value("${aulara.security.jwt.secret:}") String secret,
                                                 Environment environment) {
        return new JwtSecretValidator(secret, environment);
    }

    /**
     * A7: under a {@code prod} profile, fail fast if row-level security is disabled — the tenant-isolation
     * lock must never be off in production. No-op outside prod and where the property is at its safe default.
     */
    @Bean
    public ProdSafetyValidator prodSafetyValidator(@Value("${aulara.rls.enabled:true}") boolean rlsEnabled,
                                                   Environment environment) {
        return new ProdSafetyValidator(rlsEnabled, environment);
    }

    /**
     * Attaches the correlation interceptor to every {@code RestClient.Builder} bean (the services
     * define plain and {@code @LoadBalanced} builders manually, so a customizer would miss them).
     * Static: bean post-processors must be instantiated before regular beans.
     */
    @Bean
    public static BeanPostProcessor restClientCorrelationPostProcessor() {
        return new RestClientCorrelationPostProcessor();
    }
}
