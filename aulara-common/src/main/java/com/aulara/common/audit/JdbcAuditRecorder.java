package com.aulara.common.audit;

import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * JDBC {@link AuditRecorder}: a plain insert into {@code audit_log} on the service's own DataSource,
 * so it joins whatever transaction the mutation is running in (the same mechanism the outbox and
 * inbox use). Org and actor come from the request context — a background job or internal call with no
 * identity records nulls, which is itself meaningful ("system", not a user).
 *
 * <p>Each relational service creates the table via its own Flyway migration when it adopts auditing;
 * the expected shape is:
 * <pre>
 *   CREATE TABLE audit_log (
 *       id              BIGSERIAL PRIMARY KEY,
 *       organization_id BIGINT,
 *       actor_user_id   BIGINT,
 *       actor_role      VARCHAR(20),
 *       action          VARCHAR(80)  NOT NULL,
 *       entity_type     VARCHAR(60)  NOT NULL,
 *       entity_id       VARCHAR(64),
 *       summary         VARCHAR(1000),
 *       reason          VARCHAR(1000),
 *       at              TIMESTAMP    NOT NULL DEFAULT now()
 *   );
 *   CREATE INDEX idx_audit_org_at ON audit_log (organization_id, at DESC);
 * </pre>
 */
public class JdbcAuditRecorder implements AuditRecorder {

    private static final String INSERT =
            "INSERT INTO audit_log (organization_id, actor_user_id, actor_role, action, entity_type, "
                    + "entity_id, summary, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;

    public JdbcAuditRecorder(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public JdbcAuditRecorder(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void recordFor(Long organizationId, String action, String entityType, String entityId,
                          String summary, String reason) {
        CurrentUser actor = CurrentUserContext.get();
        Long actorUserId = actor != null ? actor.userId() : null;
        String actorRole = actor != null && actor.role() != null ? actor.role().name() : null;
        jdbcTemplate.update(INSERT, organizationId, actorUserId, actorRole, action, entityType,
                truncate(entityId, 64), truncate(summary, 1000), truncate(reason, 1000));
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
