-- One PostgreSQL container, one database per service (database-per-service, blueprint §2.1).
CREATE DATABASE organization_db;
CREATE DATABASE user_db;
CREATE DATABASE course_db;
CREATE DATABASE session_db;
CREATE DATABASE subscription_db;
CREATE DATABASE payment_db;

-- SEC-003: the application must connect as a NON-SUPERUSER role so PostgreSQL Row-Level Security (FORCE)
-- actually applies — a superuser (like the container's POSTGRES_USER) bypasses RLS unconditionally, which
-- would silently disable the second isolation lock. This role has neither SUPERUSER nor BYPASSRLS, and it
-- owns each service schema so Flyway (running as it) can create the tables and their FORCE policies and is
-- itself subject to them. Dev-only password (loopback-only per SEC-004); in managed production the
-- operator provisions an equivalent non-superuser role and points the app datasource at it.
CREATE ROLE aulara_app WITH LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD 'aulara-local-app';

\connect organization_db
GRANT ALL ON DATABASE organization_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
\connect user_db
GRANT ALL ON DATABASE user_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
\connect course_db
GRANT ALL ON DATABASE course_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
\connect session_db
GRANT ALL ON DATABASE session_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
\connect subscription_db
GRANT ALL ON DATABASE subscription_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
\connect payment_db
GRANT ALL ON DATABASE payment_db TO aulara_app;
ALTER SCHEMA public OWNER TO aulara_app;
