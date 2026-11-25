-- School branding & photos: how a school presents itself on the public site, on its branded login and in
-- its own dashboard. Additive only — every column is nullable or defaulted, so existing centres are
-- untouched and stay exactly as they were until they fill this in.
--
-- Why these live on `organizations` (the registry table) and not on a per-tenant table: exactly the V11
-- reasoning. The public directory, the public school page and the branded login are served to
-- UNAUTHENTICATED callers with no tenant in context, so every public read stays on the one cross-tenant
-- registry row and can never touch a row-secured tenant table. Lists are stored as text[] on that row
-- (a gallery of 8 photos does not justify a child table that RLS would then have to be reasoned about).
--
-- Photos are never stored in the database: `logo_file`, `cover_file` and `gallery_files` hold only the
-- stored FILE NAMES (content-addressed, e.g. `cover-3fa9c2d1.jpg`). The bytes live on the media volume
-- under <media.dir>/schools/<slug>/ and are served from /api/public/media/schools/<slug>/<file>.
ALTER TABLE organizations
    ADD COLUMN tagline        VARCHAR(255),
    ADD COLUMN public_country VARCHAR(120),
    ADD COLUMN public_address VARCHAR(255),
    ADD COLUMN public_phone   VARCHAR(60),
    ADD COLUMN public_email   VARCHAR(255),
    ADD COLUMN public_website VARCHAR(255),
    ADD COLUMN founded_year   INTEGER,
    ADD COLUMN levels         TEXT[] NOT NULL DEFAULT '{}',
    ADD COLUMN highlights     TEXT[] NOT NULL DEFAULT '{}',
    -- The school's own primary colour: either a named preset (`theme`) or a custom `#rrggbb`. The UI turns
    -- it into a shade scale; the backend only stores and validates it.
    ADD COLUMN theme          VARCHAR(24),
    ADD COLUMN brand_color    VARCHAR(7),
    ADD COLUMN logo_file      VARCHAR(120),
    ADD COLUMN cover_file     VARCHAR(120),
    ADD COLUMN gallery_files  TEXT[] NOT NULL DEFAULT '{}';

ALTER TABLE organizations
    ADD CONSTRAINT ck_organizations_brand_color CHECK (brand_color IS NULL OR brand_color ~ '^#[0-9A-Fa-f]{6}$'),
    ADD CONSTRAINT ck_organizations_theme CHECK (theme IS NULL OR theme ~ '^[a-z][a-z0-9-]{0,23}$'),
    ADD CONSTRAINT ck_organizations_founded_year CHECK (founded_year IS NULL OR founded_year BETWEEN 1800 AND 2100),
    ADD CONSTRAINT ck_organizations_gallery_size CHECK (cardinality(gallery_files) <= 12);
