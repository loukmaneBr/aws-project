package com.aulara.organization.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Binds {@link SignupProperties} for the Phase 25 public-signup funnel. */
@Configuration
@EnableConfigurationProperties(SignupProperties.class)
public class SignupConfig {
}
