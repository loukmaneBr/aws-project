package com.aulara.course.config;

import com.aulara.common.entitlement.EntitlementCache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * The entitlement cache that backs the enrollment growth gate (Phase 18). Fed by
 * {@code SaasSubscriptionChanged} events from organization-service; fail-open, so a cold or stale cache
 * never blocks an enrollment — it only forgoes the upsell prompt until the allowance is known again.
 */
@Configuration
public class EntitlementConfig {

    @Bean
    public EntitlementCache entitlementCache(
            @Value("${aulara.entitlement.cache-ttl-minutes:5}") long ttlMinutes) {
        return new EntitlementCache(Duration.ofMinutes(ttlMinutes));
    }
}
