package com.aulara.organization.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

import java.net.URI;
import java.time.Duration;

/**
 * Wires the DynamoDB audit mirror — only when {@code aulara.audit.dynamodb.enabled=true}. With the flag
 * off (the default) none of these beans exist and {@code AuditConfig} keeps the plain JDBC recorder.
 *
 * <p>Credentials: on AWS (no endpoint override) the default chain resolves the node/pod role
 * (LabRole) — no static keys. Against DynamoDB Local (endpoint override) dummy credentials are used,
 * since the emulator accepts any.
 */
@Configuration
@ConditionalOnProperty(prefix = "aulara.audit.dynamodb", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(DynamoDbAuditProperties.class)
public class DynamoDbAuditConfig {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbAuditConfig.class);

    @Bean(destroyMethod = "close")
    public DynamoDbClient auditDynamoDbClient(DynamoDbAuditProperties props) {
        AwsCredentialsProvider credentials = props.hasEndpointOverride()
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local"))
                : DefaultCredentialsProvider.builder().build();
        DynamoDbClientBuilder builder = DynamoDbClient.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(2))
                        .socketTimeout(Duration.ofSeconds(3)))
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(Duration.ofSeconds(5))
                        .build());
        if (props.hasEndpointOverride()) {
            builder.endpointOverride(URI.create(props.endpoint()));
        }
        return builder.build();
    }

    @Bean
    public DynamoDbAuditMirror dynamoDbAuditMirror(DynamoDbClient auditDynamoDbClient,
                                                   DynamoDbAuditProperties props) {
        DynamoDbAuditMirror mirror = new DynamoDbAuditMirror(auditDynamoDbClient, props.tableName());
        if (props.createTable()) {
            try {
                mirror.ensureTable();
            } catch (RuntimeException ex) {
                // Never block startup on the mirror: Postgres remains the audit source of truth.
                log.warn("Could not ensure DynamoDB audit table {}: {}", props.tableName(), ex.toString());
            }
        }
        log.info("DynamoDB audit mirror enabled -> table {}", props.tableName());
        return mirror;
    }
}
