-- RLS test bootstrap: create a NON-SUPERUSER app role that owns the public schema, so
-- `FORCE ROW LEVEL SECURITY` actually applies to the app's connections (a SUPERUSER bypasses RLS
-- unconditionally, FORCE or not). This mirrors the production requirement: the app must connect as a
-- non-superuser role that owns the tenant tables.
CREATE ROLE aulara_app WITH LOGIN PASSWORD 'aulara_app';
GRANT ALL ON DATABASE test TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
GRANT ALL ON SCHEMA public TO aulara_app;
