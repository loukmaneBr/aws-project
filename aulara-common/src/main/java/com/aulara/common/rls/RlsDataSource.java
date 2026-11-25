package com.aulara.common.rls;

import com.aulara.common.security.TenantContext;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Wraps a service DataSource to enforce PostgreSQL Row-Level Security per connection borrow (BUILD_PLAN_V3
 * Phase 29 — the second, independent isolation lock behind the app-layer filter).
 *
 * <p>On every borrow the session GUC {@code app.current_org} is (re)set to reflect the <b>current</b>
 * tenant context, so a pooled connection can never carry another request's scope into the next borrow.
 * The FORCEd policy (see {@code V*__rls.sql}) reads that GUC:
 * <ul>
 *   <li><b>Flag on + a tenant org in context</b> — {@code app.current_org = <org>}: every tenant table is
 *       scoped to that org by policy, even when the query forgot its {@code WHERE organization_id} clause.</li>
 *   <li><b>Flag off, or a trusted no-tenant operation</b> (platform token, scheduled job, startup, event
 *       consumer, Flyway) — {@code app.current_org = 0}: the sentinel {@code 0} (never a real org id) makes
 *       the policy match every row, i.e. the cross-org maintenance bypass. Flag-off therefore falls back to
 *       the app-layer filter as the primary lock; rollback is the flag, not a migration.</li>
 * </ul>
 *
 * <p>Note: the GUC (not PostgreSQL's {@code row_security} switch) carries the toggle, because on a FORCEd
 * table {@code SET row_security = off} <em>raises an error</em> for any non-superuser rather than bypassing —
 * and the app must connect as a <b>non-superuser</b> role (a superuser bypasses RLS unconditionally, which
 * would silently disable this lock). If {@code app.current_org} is somehow never set, the policy matches no
 * rows (fail-closed).
 *
 * <p>Because the GUC is reapplied on every borrow, connection reuse across orgs is safe by construction
 * — proven by the connection-leak test under concurrency.
 */
public class RlsDataSource extends DelegatingDataSource {

    /** Sentinel org id (never issued to a real tenant) that the policy treats as the maintenance bypass. */
    private static final long MAINTENANCE_BYPASS = 0L;

    private final boolean enabled;

    public RlsDataSource(DataSource target, boolean enabled) {
        super(target);
        this.enabled = enabled;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return apply(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return apply(super.getConnection(username, password));
    }

    private Connection apply(Connection connection) throws SQLException {
        Long org = enabled ? TenantContext.orgIdOrNull() : null;
        long scope = org != null ? org : MAINTENANCE_BYPASS;
        // set_config(name, value, is_local=false) — session-scoped, parameterised (no injection).
        try (PreparedStatement statement = connection.prepareStatement("SELECT set_config('app.current_org', ?, false)")) {
            statement.setString(1, Long.toString(scope));
            statement.execute();
        }
        return connection;
    }
}
