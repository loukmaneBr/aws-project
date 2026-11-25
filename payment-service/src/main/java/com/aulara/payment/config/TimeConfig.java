package com.aulara.payment.config;

import com.aulara.common.time.OrgClock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The org-timezone clock (L11); a bean so tests can pin "now". */
@Configuration
public class TimeConfig {

    @Bean
    public OrgClock orgClock() {
        return new OrgClock();
    }
}
