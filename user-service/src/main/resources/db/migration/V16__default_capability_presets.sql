-- The capability model is now on by default (aulara.rbac.capabilities). V14 left STAFF and BRANCH_MANAGER
-- accounts write-less until that day; from it they must hold a real, campus-limited set or they could do nothing.
-- Backfill: every such account that holds no capability yet gets its role's house preset (the same sets the
-- CapabilityPreset enum applies to new accounts): STAFF = RECEPTION, BRANCH_MANAGER = BRANCH_LEAD. An account that
-- already has any row is left exactly as an admin set it. Still branch-bounded by user_branches at every write.
--
-- Flyway is a trusted no-tenant borrower; state it explicitly so the row-level-security policy on users shows the
-- backfill every school's accounts (0 = maintenance bypass, transaction-local).
SELECT set_config('app.current_org', '0', true);

INSERT INTO user_capabilities (organization_id, user_id, capability)
SELECT u.organization_id, u.id, p.capability
FROM users u
JOIN (VALUES
    ('STAFF',          'RECORD_PAYMENT'),
    ('STAFF',          'MARK_ATTENDANCE'),
    ('STAFF',          'MANAGE_ENROLLMENTS'),
    ('BRANCH_MANAGER', 'RECORD_PAYMENT'),
    ('BRANCH_MANAGER', 'VIEW_FINANCE'),
    ('BRANCH_MANAGER', 'MARK_ATTENDANCE'),
    ('BRANCH_MANAGER', 'MANAGE_SESSIONS'),
    ('BRANCH_MANAGER', 'MANAGE_SCHEDULE_TEMPLATES'),
    ('BRANCH_MANAGER', 'DECIDE_CHANGE_REQUESTS'),
    ('BRANCH_MANAGER', 'MANAGE_ENROLLMENTS'),
    ('BRANCH_MANAGER', 'MANAGE_ROOMS'),
    ('BRANCH_MANAGER', 'RUN_REPORTS')
) AS p(role, capability) ON p.role = u.role
WHERE NOT EXISTS (SELECT 1 FROM user_capabilities uc WHERE uc.user_id = u.id)
ON CONFLICT (user_id, capability) DO NOTHING;
