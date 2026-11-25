package com.aulara.common.export;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Proxy;
import java.sql.Array;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tenant export must stay valid JSON for every column type a service stores. A PostgreSQL array column reaches
 * {@link OrgExport} as a {@link java.sql.Array} — a live driver handle Jackson cannot serialize (it produced a malformed
 * bundle) — so it is exported as the list it holds.
 */
class OrgExportTest {

    /** A {@code java.sql.Array} that hands back {@code items} and records whether the driver handle was released. */
    private static Array arrayOf(Object[] items, AtomicBoolean freed) {
        return (Array) Proxy.newProxyInstance(Array.class.getClassLoader(), new Class<?>[]{Array.class}, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "getArray" -> items;
                case "free" -> {
                    freed.set(true);
                    yield null;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            };
        });
    }

    @Test
    void anArrayColumnIsExportedAsAPlainList() {
        AtomicBoolean freed = new AtomicBoolean();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 7L);
        row.put("name", "Horizon Academy");
        row.put("levels", arrayOf(new String[]{"Primary", "High"}, freed));
        row.put("gallery_files", null);

        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public List<Map<String, Object>> queryForList(String sql, Object... args) {
                return List.of(row);
            }
        };

        Map<String, Object> exported = new OrgExport(jdbc).family(7L, "organizations", "id").get(0);

        assertThat(exported.get("levels")).isEqualTo(List.of("Primary", "High"));
        assertThat(exported.get("id")).isEqualTo(7L);            // ordinary values are untouched
        assertThat(exported.get("name")).isEqualTo("Horizon Academy");
        assertThat(exported).containsEntry("gallery_files", null);
        assertThat(freed).isTrue();                              // the driver handle is released
    }

    @Test
    void valuesThatAreNotArraysPassThroughUnchanged() {
        Object plain = "text";
        assertThat(OrgExport.jsonReady(plain)).isSameAs(plain);
        assertThat(OrgExport.jsonReady(null)).isNull();
    }
}
