package com.aulara.common.idempotency;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the op-id store against a real (in-memory) database: the first claim of an (org, opId) wins
 * and any duplicate is recognized (returns the first outcome), while the same op-id under a different
 * organization is an independent operation — the unique constraint is the arbiter.
 */
@Tag("failure-mode") // duplicate-request idempotency (Phase 29 resilience pack)
class JdbcClientOperationStoreTest {

    private JdbcClientOperationStore store;

    @BeforeEach
    void setUp() {
        DataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:client_ops_test;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS client_operations");
        jdbc.execute("""
                CREATE TABLE client_operations (
                    organization_id BIGINT       NOT NULL,
                    op_id           VARCHAR(64)  NOT NULL,
                    endpoint        VARCHAR(120) NOT NULL,
                    result_ref      TEXT,
                    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
                    CONSTRAINT uq_client_operations UNIQUE (organization_id, op_id)
                )""");
        store = new JdbcClientOperationStore(dataSource);
    }

    @Test
    void firstClaimWinsAndTheDuplicateReplaysTheOutcome() {
        assertThat(store.claim(1L, "op-abc", "POST /api/payments")).isTrue();
        assertThat(store.resultOf(1L, "op-abc")).isEmpty(); // claimed, not yet resolved

        store.saveResult(1L, "op-abc", "{\"id\":42,\"status\":\"CREATED\"}");

        // The duplicate does not win the claim, and reads back the first outcome.
        assertThat(store.claim(1L, "op-abc", "POST /api/payments")).isFalse();
        assertThat(store.resultOf(1L, "op-abc")).contains("{\"id\":42,\"status\":\"CREATED\"}");
    }

    @Test
    void theSameKeyUnderAnotherOrganizationIsAFreshOperation() {
        assertThat(store.claim(1L, "shared-key", "POST /api/payments")).isTrue();
        assertThat(store.claim(2L, "shared-key", "POST /api/payments")).isTrue();
    }
}
