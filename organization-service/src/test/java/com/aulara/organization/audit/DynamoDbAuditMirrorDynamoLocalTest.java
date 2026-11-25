package com.aulara.organization.audit;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Real round-trip against DynamoDB Local: the table is created, entries land under the org's key. */
@Testcontainers(disabledWithoutDocker = true)
class DynamoDbAuditMirrorDynamoLocalTest {

    @Container
    static final GenericContainer<?> DYNAMO = new GenericContainer<>("amazon/dynamodb-local:2.5.4")
            .withExposedPorts(8000);

    private DynamoDbClient client() {
        return DynamoDbClient.builder()
                .endpointOverride(URI.create("http://" + DYNAMO.getHost() + ":" + DYNAMO.getMappedPort(8000)))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")))
                .httpClient(UrlConnectionHttpClient.create())
                .build();
    }

    @Test
    void writesAuditEntriesUnderTheOrgPartition() {
        try (DynamoDbClient client = client()) {
            DynamoDbAuditMirror mirror = new DynamoDbAuditMirror(client, "aulara-audit");
            mirror.ensureTable();
            mirror.ensureTable(); // idempotent

            mirror.put(new DynamoDbAuditMirror.Entry(5L, 11L, "PLATFORM_ADMIN", "invoice.voided",
                    "Invoice", "42", "voided duplicate", "duplicate charge", Instant.now()));
            mirror.put(new DynamoDbAuditMirror.Entry(5L, null, null, "organization.exported",
                    "Organization", "5", "export", null, Instant.now()));
            mirror.put(new DynamoDbAuditMirror.Entry(6L, null, null, "organization.archived",
                    "Organization", "6", "other tenant", null, Instant.now()));

            List<Map<String, AttributeValue>> org5 = client.query(QueryRequest.builder()
                    .tableName("aulara-audit")
                    .keyConditionExpression("pk = :pk")
                    .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS("ORG#5")))
                    .build()).items();

            assertThat(org5).hasSize(2);
            assertThat(org5).extracting(i -> i.get("action").s())
                    .containsExactlyInAnyOrder("invoice.voided", "organization.exported");
            Map<String, AttributeValue> voided = org5.stream()
                    .filter(i -> i.get("action").s().equals("invoice.voided")).findFirst().orElseThrow();
            assertThat(voided.get("actorUserId").n()).isEqualTo("11");
            assertThat(voided.get("reason").s()).isEqualTo("duplicate charge");
            assertThat(voided.get("service").s()).isEqualTo("organization-service");
            // Nulls are omitted rather than stored.
            assertThat(org5).anySatisfy(i -> assertThat(i).doesNotContainKey("reason"));
        }
    }
}
