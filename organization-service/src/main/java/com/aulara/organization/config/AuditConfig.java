package com.aulara.organization.config;

import com.aulara.common.audit.AuditQuery;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.audit.JdbcAuditQuery;
import com.aulara.common.audit.JdbcAuditRecorder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Wires the uniform audit trail (Phase 26) on this service's DataSource — recorder + query. */
@Configuration
public class AuditConfig {

    @Bean
    public AuditRecorder auditRecorder(DataSource dataSource) {
        return new JdbcAuditRecorder(dataSource);
    }

    @Bean
    public AuditQuery auditQuery(DataSource dataSource) {
        return new JdbcAuditQuery(dataSource);
    }
}
