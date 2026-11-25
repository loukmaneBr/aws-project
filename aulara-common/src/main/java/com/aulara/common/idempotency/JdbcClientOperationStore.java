package com.aulara.common.idempotency;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

/**
 * JDBC {@link ClientOperationStore}: the claim is an insert guarded by
 * {@code UNIQUE(organization_id, op_id)}, so the database — not application logic — is the arbiter of
 * "already done", correct under a concurrent double-tap. Each adopting service creates the table in
 * its own Flyway migration (Phase 13); the expected shape is:
 * <pre>
 *   CREATE TABLE client_operations (
 *       organization_id BIGINT       NOT NULL,
 *       op_id           VARCHAR(64)  NOT NULL,
 *       endpoint        VARCHAR(120) NOT NULL,
 *       result_ref      TEXT,
 *       created_at      TIMESTAMP    NOT NULL DEFAULT now(),
 *       CONSTRAINT uq_client_operations UNIQUE (organization_id, op_id)
 *   );
 * </pre>
 */
public class JdbcClientOperationStore implements ClientOperationStore {

    private static final String CLAIM =
            "INSERT INTO client_operations (organization_id, op_id, endpoint) VALUES (?, ?, ?)";
    private static final String SAVE_RESULT =
            "UPDATE client_operations SET result_ref = ? WHERE organization_id = ? AND op_id = ?";
    private static final String SELECT_RESULT =
            "SELECT result_ref FROM client_operations WHERE organization_id = ? AND op_id = ?";

    private final JdbcTemplate jdbcTemplate;

    public JdbcClientOperationStore(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public JdbcClientOperationStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean claim(long organizationId, String opId, String endpoint) {
        try {
            jdbcTemplate.update(CLAIM, organizationId, opId, endpoint);
            return true;
        } catch (DuplicateKeyException alreadyClaimed) {
            return false;
        }
    }

    @Override
    public void saveResult(long organizationId, String opId, String resultRef) {
        jdbcTemplate.update(SAVE_RESULT, resultRef, organizationId, opId);
    }

    @Override
    public Optional<String> resultOf(long organizationId, String opId) {
        List<String> refs = jdbcTemplate.queryForList(SELECT_RESULT, String.class, organizationId, opId);
        return refs.isEmpty() ? Optional.empty() : Optional.ofNullable(refs.get(0));
    }
}
