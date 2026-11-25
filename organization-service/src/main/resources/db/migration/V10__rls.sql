-- BUILD_PLAN_V3 Phase 29: Row-Level Security — the second, independent isolation lock behind the
-- app-layer filter — fanned out to organization-service's per-org tables. Same mechanism as
-- course-service's V9: FORCEd per-table policies scoped to app.current_org, which the kernel
-- RlsDataSource sets per connection from the request's tenant. The app MUST connect as a NON-SUPERUSER
-- role (a superuser bypasses RLS entirely). app.current_org carries the toggle: a real org id -> that
-- org's rows only; 0 -> the sentinel for a trusted no-tenant borrow (platform, jobs, consumers, Flyway)
-- -> every row (maintenance bypass), which is also the whole flag-off state; unset -> no row (fail-closed).
--
-- Scope is DELIBERATELY narrow here. `organizations` is the ONE cross-tenant registry surface (ADR-004)
-- and is keyed by its own id, not organization_id — it is NOT row-secured. The global commercial catalog
-- (saas_plans, plan_bands) has no tenant column and must stay readable to every org. What IS secured:
-- the per-org rows a tenant owner can reach (their branches, their SaaS subscription, their invoices,
-- their usage). The platform console and the trial/reconciliation jobs read these cross-org WITHOUT a
-- tenant in context (sentinel bypass), so they are unaffected.
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['branches', 'saas_subscriptions', 'invoices',
                             'org_active_enrollments', 'org_usage'] LOOP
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
