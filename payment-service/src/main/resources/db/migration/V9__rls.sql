-- BUILD_PLAN_V3 Phase 29: Row-Level Security — the second, independent isolation lock behind the
-- app-layer filter — fanned out to payment-service's money tables. Same mechanism as course-service's
-- V9: FORCEd per-table policies scoped to app.current_org, which the kernel RlsDataSource sets per
-- connection from the request's tenant. The app MUST connect as a NON-SUPERUSER role (a superuser
-- bypasses RLS entirely). app.current_org carries the toggle: a real org id -> that org's rows only;
-- 0 -> the sentinel for a trusted no-tenant borrow (platform, jobs, consumers, Flyway) -> every row
-- (maintenance bypass), which is also the whole flag-off state; unset -> no row (fail-closed).
--
-- Scope: the receivables/ledger domain. The receipt-numbering counter (receipt_counters), idempotency
-- infra (client_operations) and the outbox/audit/job tables are excluded — they are mechanism/infra,
-- always touched with the org already known or by context-free background paths. student money is the
-- highest-stakes surface, so this lock is proved end-to-end in RlsIsolationTest.
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['payments', 'charges', 'installment_plans',
                             'payment_allocations', 'receipts'] LOOP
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
