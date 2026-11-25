package com.aulara.organization.config;

import com.aulara.organization.security.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** BCrypt encoder for the bootstrap platform credential, plus the JWT signing properties. */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class PlatformSecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
