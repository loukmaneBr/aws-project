-- SEC-008: enforce case-insensitive email uniqueness per organization at the database level, as a
-- backstop to the application-layer normalization (trim + lowercase on every write path in UserService).
-- Prevents two rows that differ only in email case (e.g. John@x.com vs john@x.com) from ever coexisting
-- within one tenant, which previously let duplicate / again-unreachable accounts be created.
CREATE UNIQUE INDEX uq_users_org_lower_email
    ON users (organization_id, lower(email)) WHERE email IS NOT NULL;
