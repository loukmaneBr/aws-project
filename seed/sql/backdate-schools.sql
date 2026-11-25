-- Demo history for the Super Admin dashboard, applied by scripts/reset-and-seed.sh right after the schools exist.
--
-- The seeders create every school "now", which would draw the growth chart as one tall bar in the current month.
-- This spreads their creation dates over the last ~11 months (the dates are not exposed to schools; only the platform
-- console reads them) and lets the trial school's trial run out in a few days, so the dashboard shows a real
-- "trial ending" alert. Safe to re-run: every date is derived from now(), and only these slugs are touched.
--
-- Runs as the database superuser (organization_db). Never part of a migration: it is demo data, not schema.

UPDATE organizations o
SET created_at = now() - (v.days * INTERVAL '1 day')
FROM (VALUES
    ('horizon-academy',       318),
    ('lycee-les-cedres',      275),
    ('al-amal-international', 236),
    ('green-valley-school',   190),
    ('etoile-du-savoir',      141),
    ('nour-al-ilm-school',     97),
    ('maplewood-academy',      58),
    ('sahara-tech-school',     34),
    ('oasis-language-school',  21)
) AS v(slug, days)
WHERE o.slug = v.slug;

-- A subscription starts when its school does; an annual term runs one year from then.
UPDATE saas_subscriptions s
SET created_at   = o.created_at,
    period_start = o.created_at::date,
    period_end   = (o.created_at + INTERVAL '1 year')::date - 1
FROM organizations o
WHERE s.organization_id = o.id
  AND o.slug IN ('horizon-academy', 'lycee-les-cedres', 'al-amal-international', 'green-valley-school',
                 'etoile-du-savoir', 'nour-al-ilm-school', 'maplewood-academy', 'sahara-tech-school',
                 'oasis-language-school');

-- The trial school's trial ends in four days (the dashboard warns from seven).
UPDATE saas_subscriptions s
SET trial_ends_at = current_date + 4
FROM organizations o
WHERE s.organization_id = o.id AND o.slug = 'oasis-language-school' AND s.status = 'TRIALING';
