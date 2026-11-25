package com.aulara.common.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC {@link AuditQuery}. Org scope is always bound as the first predicate — there is no code path
 * that omits it — with optional entity-type/id narrowing, ordered newest-first and paginated.
 */
public class JdbcAuditQuery implements AuditQuery {

    private static final int MAX_PAGE_SIZE = 200;

    private static final RowMapper<AuditEntry> MAPPER = (rs, rowNum) -> {
        Timestamp at = rs.getTimestamp("at");
        return new AuditEntry(
                rs.getLong("id"),
                (Long) rs.getObject("organization_id"),
                (Long) rs.getObject("actor_user_id"),
                rs.getString("actor_role"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("summary"),
                rs.getString("reason"),
                at != null ? at.toLocalDateTime() : null);
    };

    private final JdbcTemplate jdbcTemplate;

    public JdbcAuditQuery(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public JdbcAuditQuery(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<AuditEntry> find(long organizationId, String entityType, String entityId, int page, int size) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, organization_id, actor_user_id, actor_role, action, entity_type, entity_id, "
                        + "summary, reason, at FROM audit_log WHERE organization_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(organizationId);
        appendFilters(sql, args, entityType, entityId);
        sql.append(" ORDER BY at DESC, id DESC LIMIT ? OFFSET ?");
        int clampedSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        args.add(clampedSize);
        args.add((long) Math.max(page, 0) * clampedSize);
        return jdbcTemplate.query(sql.toString(), MAPPER, args.toArray());
    }

    @Override
    public long count(long organizationId, String entityType, String entityId) {
        StringBuilder sql = new StringBuilder("SELECT count(*) FROM audit_log WHERE organization_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(organizationId);
        appendFilters(sql, args, entityType, entityId);
        Long count = jdbcTemplate.queryForObject(sql.toString(), Long.class, args.toArray());
        return count != null ? count : 0L;
    }

    private static void appendFilters(StringBuilder sql, List<Object> args, String entityType, String entityId) {
        if (entityType != null && !entityType.isBlank()) {
            sql.append(" AND entity_type = ?");
            args.add(entityType);
        }
        if (entityId != null && !entityId.isBlank()) {
            sql.append(" AND entity_id = ?");
            args.add(entityId);
        }
    }
}
