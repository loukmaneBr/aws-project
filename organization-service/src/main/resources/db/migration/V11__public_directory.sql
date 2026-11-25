-- Public school directory (support for the Flutter frontend's public surface). Three columns that let a
-- centre OPT IN to a public listing and curate exactly what the world may see. Everything defaults to
-- PRIVATE: an existing centre is invisible in the directory until it deliberately turns listing on.
--
-- Why these live on `organizations` — the ONE cross-tenant registry table, which V10__rls.sql leaves
-- deliberately NOT row-secured — and never on a per-tenant table: the directory is served to
-- UNAUTHENTICATED callers with no tenant in context, and under RLS a no-tenant connection runs with the
-- app.current_org = 0 maintenance bypass (see the kernel RlsDataSource). RLS therefore does NOT shield a
-- tenant table on the public path. Keeping every public read on the registry table means it can never
-- touch `branches` or any other row-secured tenant data — isolation is preserved by construction.
ALTER TABLE organizations
    ADD COLUMN public_listed      BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN public_city        VARCHAR(120),
    ADD COLUMN public_description  VARCHAR(1000);

-- The directory's hot path is "listed rows, ordered by name". A partial index over only the opted-in
-- rows keeps it small no matter how large the tenant registry grows.
CREATE INDEX idx_organizations_public ON organizations (name) WHERE public_listed = true;
