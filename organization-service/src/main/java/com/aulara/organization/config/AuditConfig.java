package com.aulara.organization.config;

import com.aulara.common.audit.AuditQuery;
import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.audit.JdbcAuditQuery;
import com.aulara.common.audit.JdbcAuditRecorder;
import com.aulara.organization.audit.DynamoDbAuditMirror;
import com.aulara.organization.audit.MirroringAuditRecorder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Wires the uniform audit trail (Phase 26) on this service's DataSource — recorder + query. */
@Configuration
public class AuditConfig {

    /**
     * The JDBC recorder, optionally decorated with the DynamoDB mirror. The mirror bean only exists when
     * {@code aulara.audit.dynamodb.enabled=true}; otherwise this is exactly the plain JDBC recorder.
     */
    @Bean
    public AuditRecorder auditRecorder(DataSource dataSource, ObjectProvider<DynamoDbAuditMirror> dynamoDbMirror) {
        AuditRecorder jdbc = new JdbcAuditRecorder(dataSource);
        DynamoDbAuditMirror mirror = dynamoDbMirror.getIfAvailable();
        return mirror == null ? jdbc : new MirroringAuditRecorder(jdbc, mirror);
    }

    @Bean
    public AuditQuery auditQuery(DataSource dataSource) {
        return new JdbcAuditQuery(dataSource);
    }
}
