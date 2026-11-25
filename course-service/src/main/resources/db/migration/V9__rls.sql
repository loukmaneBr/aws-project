-- BUILD_PLAN_V3 Phase 29: Row-Level Security as the second, independent isolation lock behind the
-- app-layer filter. FORCE so even the table owner (the app connects as owner) is subject; the policy
-- scopes every row to app.current_org, which the kernel RlsDataSource sets per connection from the
-- request's tenant. The app MUST connect as a NON-SUPERUSER role — a superuser bypasses RLS entirely.
--
-- app.current_org carries the toggle (PostgreSQL's row_security switch cannot: on a FORCEd table it
-- errors for a non-superuser instead of bypassing):
--   * a real org id -> that org's rows only (the tenant lock, independent of any WHERE clause);
--   * 0 -> the sentinel the kernel sets for a trusted no-tenant borrow (platform, jobs, consumers,
--     Flyway) and for the whole flag-off state -> the policy matches every row (maintenance bypass);
--   * unset -> matches no row (fail-closed) — a raw connection that skipped the kernel sees nothing.
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['courses', 'enrollments'] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format($policy$
            CREATE POLICY rls_org_isolation ON %I
                USING (current_setting('app.current_org', true)::bigint = 0
                       OR organization_id = current_setting('app.current_org', true)::bigint)
                WITH CHECK (current_setting('app.current_org', true)::bigint = 0
                       OR organization_id = current_setting('app.current_org', true)::bigint)
        $policy$, t);
    END LOOP;
END $$;
