package com.aulara.common.purge;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Org-cascade delete primitives for the offboarding purge (BUILD_PLAN_V3 Phase 26). Each service's
 * purge is an explicit child → parent script built from these calls, so intra-service FKs are honoured
 * and every table is named on purpose. Table/column names are code constants, never user input.
 *
 * <p>The cascade runs inside the calling {@code @Transactional} method, so an org is either fully gone
 * or untouched — a partial purge can never leave a half-deleted tenant.
 */
public class OrgPurge {

    private final JdbcTemplate jdbcTemplate;

    public OrgPurge(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public OrgPurge(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** {@code DELETE FROM table WHERE column = ?} — for tables keyed by org (column is usually organization_id). */
    public int deleteBy(long organizationId, String table, String column) {
        return jdbcTemplate.update("DELETE FROM " + table + " WHERE " + column + " = ?", organizationId);
    }

    /**
     * A child table with no org column of its own, deleted via its parent:
     * {@code DELETE FROM child WHERE fk IN (SELECT id FROM parent WHERE organization_id = ?)}.
     * Run before the parent is purged.
     */
    public int deleteChildByParent(long organizationId, String childTable, String fkColumn, String parentTable) {
        return jdbcTemplate.update("DELETE FROM " + childTable + " WHERE " + fkColumn
                + " IN (SELECT id FROM " + parentTable + " WHERE organization_id = ?)", organizationId);
    }
}
