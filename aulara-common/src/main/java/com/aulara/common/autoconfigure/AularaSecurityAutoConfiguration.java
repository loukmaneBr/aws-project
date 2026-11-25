package com.aulara.common.autoconfigure;

import com.aulara.common.security.CapabilityGuard;
import com.aulara.common.security.TenantFallbackPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Security helpers that must exist in EVERY application context — web or not. Controllers that depend on
 * them are component-scanned and instantiated even in a non-servlet context (the RLS isolation tests run
 * with {@code WebEnvironment.NONE}), so this stays out of the servlet-gated
 * {@link AularaCommonAutoConfiguration}, whose filters genuinely only make sense in a web app.
 */
@AutoConfiguration
public class AularaSecurityAutoConfiguration {

    /**
     * Phase K: the flag-aware capability gate. Default off, where it is the legacy admin-level gate, so
     * every service can adopt {@code guard.require(...)} at its write paths with no behaviour change until
     * {@code aulara.rbac.capabilities} is switched on.
     */
    @Bean
    @ConditionalOnMissingBean
    public CapabilityGuard capabilityGuard(@Value("${aulara.rbac.capabilities:false}") boolean enabled) {
        return new CapabilityGuard(enabled);
    }

    /**
     * M1: the fail-closed tenant-fallback policy. A missing org resolves to the default only under an
     * explicit dev/test profile; in prod it fails closed instead of silently operating on org #1.
     */
    @Bean
    @ConditionalOnMissingBean
    public TenantFallbackPolicy tenantFallbackPolicy(Environment environment,
                                                     @Value("${aulara.default-org-id:1}") long defaultOrgId) {
        return new TenantFallbackPolicy(environment, defaultOrgId);
    }
}
