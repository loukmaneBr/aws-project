package com.aulara.user.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Head counts and the owner of each school for the platform console (organization-service). Under {@code /internal}:
 * not routed through the gateway, so only reachable inside the trusted network. It runs without a tenant, so the
 * row-level-security maintenance sentinel applies and the counts span every school. Counts only: no person's data
 * beyond the owner's name and email leaves this service.
 */
@RestController
@RequestMapping("/internal/stats")
public class InternalStatsController {

    public record OrgUserCounts(long users, long teachers, long students, long parents, long staff) {
    }

    public record OwnerInfo(Long userId, String name, String email, boolean active) {
    }

    private final JdbcTemplate jdbc;

    public InternalStatsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Active users per school, by role group; {@code organizationId} narrows it to one school (a school reading itself). */
    @GetMapping("/by-org")
    public Map<Long, OrgUserCounts> byOrganization(@RequestParam(required = false) Long organizationId) {
        Map<Long, long[]> acc = new LinkedHashMap<>(); // users, teachers, students, parents, staff
        String sql = "SELECT organization_id, role, count(*) AS n FROM users WHERE status = 'ACTIVE' "
                + (organizationId != null ? "AND organization_id = ? " : "") + "GROUP BY organization_id, role";
        Object[] args = organizationId != null ? new Object[]{organizationId} : new Object[0];
        jdbc.query(sql, rs -> {
            long[] c = acc.computeIfAbsent(rs.getLong("organization_id"), k -> new long[5]);
            long n = rs.getLong("n");
            c[0] += n;
            switch (rs.getString("role")) {
                case "TEACHER" -> c[1] += n;
                case "STUDENT" -> c[2] += n;
                case "PARENT" -> c[3] += n;
                default -> c[4] += n; // OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF
            }
        }, args);
        Map<Long, OrgUserCounts> out = new LinkedHashMap<>();
        acc.forEach((org, c) -> out.put(org, new OrgUserCounts(c[0], c[1], c[2], c[3], c[4])));
        return out;
    }

    /** The school's owner: its first active OWNER, otherwise any OWNER (a signup shell has an inactive one). */
    @GetMapping("/owner")
    public OwnerInfo owner(@RequestParam long organizationId) {
        List<OwnerInfo> found = jdbc.query("SELECT id, name, email, status FROM users WHERE organization_id = ? "
                        + "AND role = 'OWNER' ORDER BY (status = 'ACTIVE') DESC, id ASC LIMIT 1",
                (rs, i) -> new OwnerInfo(rs.getLong("id"), rs.getString("name"), rs.getString("email"),
                        "ACTIVE".equals(rs.getString("status"))), organizationId);
        return found.isEmpty() ? null : found.get(0);
    }
}
