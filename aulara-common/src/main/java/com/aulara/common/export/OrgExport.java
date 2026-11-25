package com.aulara.common.export;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-tenant export support (BUILD_PLAN_V3 Phase 26): reads one organization's rows, family by family,
 * as generic JSON-ready maps. Org-scoped by construction — a family is always read with its org
 * predicate bound. Each service declares the families it owns (family name → table + column), and the
 * completeness guard proves that list covers every tenant entity, so a new entity cannot silently miss
 * export.
 */
public class OrgExport {

    private final JdbcTemplate jdbcTemplate;

    public OrgExport(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    public OrgExport(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** One family's rows for the org, as ordered column→value maps. */
    public List<Map<String, Object>> family(long organizationId, String table, String column) {
        List<Map<String, Object>> rows =
                jdbcTemplate.queryForList("SELECT * FROM " + table + " WHERE " + column + " = ?", organizationId);
        rows.forEach(row -> row.replaceAll((name, value) -> jsonReady(value)));
        return rows;
    }

    /**
     * A PostgreSQL array column (e.g. {@code text[]}) reaches us as a {@link java.sql.Array} — a live driver handle that
     * Jackson cannot serialize (it produced a malformed bundle). Export it as the plain list it represents. Every other
     * value is already JSON-ready and is returned unchanged.
     */
    static Object jsonReady(Object value) {
        if (!(value instanceof java.sql.Array array)) {
            return value;
        }
        try {
            Object items = array.getArray();
            return items instanceof Object[] objects ? java.util.Arrays.asList(objects) : items;
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Could not read an array column for the organization export", e);
        } finally {
            try {
                array.free();
            } catch (java.sql.SQLException ignored) {
                // releasing the driver handle is best-effort
            }
        }
    }

    /**
     * Reads every declared family for the org. {@code families} maps family name → {@code table:column}
     * (column defaults to {@code organization_id} when omitted).
     */
    public Map<String, List<Map<String, Object>>> all(long organizationId, Map<String, String> families) {
        Map<String, List<Map<String, Object>>> bundle = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : families.entrySet()) {
            String spec = entry.getValue();
            int colon = spec.indexOf(':');
            String table = colon >= 0 ? spec.substring(0, colon) : spec;
            String column = colon >= 0 ? spec.substring(colon + 1) : "organization_id";
            bundle.put(entry.getKey(), family(organizationId, table, column));
        }
        return bundle;
    }
}
