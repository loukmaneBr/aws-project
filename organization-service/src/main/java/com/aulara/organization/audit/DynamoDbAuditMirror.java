package com.aulara.organization.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes one audit entry to DynamoDB. Items are keyed per tenant so an org's history is a single
 * Query: {@code pk = "ORG#<id>"} (or {@code ORG#none} for org-less system actions) and
 * {@code sk = "<ISO-instant>#<uuid>"} (time-ordered, collision-free). Null fields are omitted.
 */
public class DynamoDbAuditMirror {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbAuditMirror.class);
    static final String SERVICE = "organization-service";

    private final DynamoDbClient dynamoDb;
    private final String tableName;

    public DynamoDbAuditMirror(DynamoDbClient dynamoDb, String tableName) {
        this.dynamoDb = dynamoDb;
        this.tableName = tableName;
    }

    public String tableName() {
        return tableName;
    }

    /** One audit entry, captured at record time (the actor is read on the request thread). */
    public record Entry(Long organizationId, Long actorUserId, String actorRole, String action,
                        String entityType, String entityId, String summary, String reason,
                        Instant at) {
    }

    public void put(Entry e) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("pk", s("ORG#" + (e.organizationId() == null ? "none" : e.organizationId())));
        item.put("sk", s(e.at() + "#" + UUID.randomUUID()));
        item.put("service", s(SERVICE));
        item.put("recordedAt", s(e.at().toString()));
        putIfPresent(item, "action", e.action());
        putIfPresent(item, "entityType", e.entityType());
        putIfPresent(item, "entityId", e.entityId());
        putIfPresent(item, "summary", e.summary());
        putIfPresent(item, "reason", e.reason());
        putIfPresent(item, "actorRole", e.actorRole());
        if (e.organizationId() != null) {
            item.put("organizationId", AttributeValue.fromN(e.organizationId().toString()));
        }
        if (e.actorUserId() != null) {
            item.put("actorUserId", AttributeValue.fromN(e.actorUserId().toString()));
        }
        dynamoDb.putItem(PutItemRequest.builder().tableName(tableName).item(item).build());
    }

    /** Local-only convenience: create the table if it does not exist (on AWS, IaC owns it). */
    public void ensureTable() {
        try {
            dynamoDb.createTable(CreateTableRequest.builder()
                    .tableName(tableName)
                    .billingMode(BillingMode.PAY_PER_REQUEST)
                    .attributeDefinitions(
                            AttributeDefinition.builder().attributeName("pk").attributeType(ScalarAttributeType.S).build(),
                            AttributeDefinition.builder().attributeName("sk").attributeType(ScalarAttributeType.S).build())
                    .keySchema(
                            KeySchemaElement.builder().attributeName("pk").keyType(KeyType.HASH).build(),
                            KeySchemaElement.builder().attributeName("sk").keyType(KeyType.RANGE).build())
                    .build());
            dynamoDb.waiter().waitUntilTableExists(r -> r.tableName(tableName));
            log.info("Created DynamoDB audit table {}", tableName);
        } catch (ResourceInUseException alreadyThere) {
            log.debug("DynamoDB audit table {} already exists", tableName);
        }
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }

    private static void putIfPresent(Map<String, AttributeValue> item, String key, String value) {
        if (value != null && !value.isEmpty()) {
            item.put(key, s(value));
        }
    }
}
