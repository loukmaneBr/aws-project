package com.aulara.organization.audit;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.audit.JdbcAuditRecorder;
import com.aulara.organization.config.AuditConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** The mirror is strictly opt-in: with the flag off the service keeps the plain JDBC recorder. */
class DynamoDbAuditWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // Never connected: the recorders only wrap it.
            .withBean(DataSource.class, () -> new DriverManagerDataSource("jdbc:postgresql://localhost:1/none"))
            .withUserConfiguration(DynamoDbAuditConfig.class, AuditConfig.class);

    @Test
    void flagOffKeepsThePlainJdbcRecorderAndCreatesNoAwsClient() {
        runner.run(ctx -> {
            assertThat(ctx.getBean(AuditRecorder.class)).isInstanceOf(JdbcAuditRecorder.class);
            assertThat(ctx).doesNotHaveBean(DynamoDbClient.class);
            assertThat(ctx).doesNotHaveBean(DynamoDbAuditMirror.class);
        });
    }

    @Test
    void flagOnDecoratesTheRecorderWithTheMirror() {
        runner.withPropertyValues(
                        "aulara.audit.dynamodb.enabled=true",
                        "aulara.audit.dynamodb.endpoint=http://localhost:1",
                        "aulara.audit.dynamodb.table-name=audit-x")
                .run(ctx -> {
                    assertThat(ctx.getBean(AuditRecorder.class)).isInstanceOf(MirroringAuditRecorder.class);
                    assertThat(ctx.getBean(DynamoDbAuditMirror.class).tableName()).isEqualTo("audit-x");
                });
    }
}
