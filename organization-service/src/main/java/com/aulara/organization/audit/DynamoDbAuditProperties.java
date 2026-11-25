package com.aulara.organization.audit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Optional DynamoDB mirror of the audit trail (AWS deployment, Deliverable #5).
 *
 * @param enabled     master switch; OFF by default, so the service behaves exactly as before
 * @param tableName   the DynamoDB table (partition key {@code pk}, sort key {@code sk})
 * @param region      AWS region
 * @param endpoint    optional endpoint override (DynamoDB Local / LocalStack); blank on AWS
 * @param createTable create the table at startup if missing (local only — on AWS, IaC owns the table)
 */
@ConfigurationProperties("aulara.audit.dynamodb")
public record DynamoDbAuditProperties(
        boolean enabled,
        String tableName,
        String region,
        String endpoint,
        boolean createTable) {

    public DynamoDbAuditProperties {
        if (tableName == null || tableName.isBlank()) {
            tableName = "aulara-audit";
        }
        if (region == null || region.isBlank()) {
            region = "us-east-1";
        }
    }

    public boolean hasEndpointOverride() {
        return endpoint != null && !endpoint.isBlank();
    }
}
