package com.aulara.organization.config;

import com.aulara.organization.audit.PlatformAuditInterceptor;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.PlatformAuditRepository;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Wires the platform audit trail onto the operator surface (V17). */
@Configuration
public class PlatformWebConfig implements WebMvcConfigurer {

    private final PlatformAuditRepository audit;
    private final OrganizationRepository organizations;

    public PlatformWebConfig(PlatformAuditRepository audit, OrganizationRepository organizations) {
        this.audit = audit;
        this.organizations = organizations;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PlatformAuditInterceptor(audit, organizations))
                .addPathPatterns("/api/platform/**");
    }
}
