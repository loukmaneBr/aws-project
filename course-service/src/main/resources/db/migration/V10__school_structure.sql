-- Role 3 (K-12 school model, matrix D1/D3): the school's structure lives next to its courses.
--
--   levels, subjects           the school's vocabulary (grade stages; what is taught)
--   academic_years, terms      the calendar; one year is ACTIVE at a time; closing a term locks its grades
--   school_classes             "6A · 2026-27": a level, a year, a campus, a capacity, a homeroom teacher
--   class_subjects             what a class is taught, by whom, how many hours a week, with what weight; each row owns a
--                              normal `courses` row, so sessions, attendance, rosters and branch scope work unchanged
--   teacher_subjects           which subjects a teacher is qualified to teach
--   class_enrollments          a student's place in a class for a year; ONE ACTIVE class per student per year (partial unique
--                              index); history is kept (TRANSFERRED / WITHDRAWN), never deleted
--   audit_log                  the same uniform trail every other service keeps (term reopened, student transferred, ...)
--
-- Every new tenant table carries organization_id NOT NULL from the start (there is nothing to backfill) and is row-level
-- secured exactly like courses / enrollments (V9). They are all in OrgExportService and OrgPurgeService.

CREATE TABLE levels (
    id              BIGSERIAL    PRIMARY KEY,
    organization_id BIGINT       NOT NULL,
    code            VARCHAR(20)  NOT NULL,
    name            VARCHAR(100) NOT NULL,
    ordinal         INT          NOT NULL DEFAULT 0,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_levels_org_code UNIQUE (organization_id, code)
);

CREATE TABLE subjects (
    id                  BIGSERIAL    PRIMARY KEY,
    organization_id     BIGINT       NOT NULL,
    code                VARCHAR(20)  NOT NULL,
    name                VARCHAR(100) NOT NULL,
    default_coefficient NUMERIC(4,2) NOT NULL DEFAULT 1.00,
    active              BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_subjects_org_code UNIQUE (organization_id, code),
    CONSTRAINT ck_subjects_coefficient CHECK (default_coefficient > 0)
);

CREATE TABLE academic_years (
    id              BIGSERIAL   PRIMARY KEY,
    organization_id BIGINT      NOT NULL,
    name            VARCHAR(50) NOT NULL,
    start_date      DATE        NOT NULL,
    end_date        DATE        NOT NULL,
    status          VARCHAR(10) NOT NULL DEFAULT 'PLANNED',
    created_at      TIMESTAMP   NOT NULL DEFAULT now(),
    CONSTRAINT uq_years_org_name UNIQUE (organization_id, name),
    CONSTRAINT ck_years_status CHECK (status IN ('PLANNED', 'ACTIVE', 'CLOSED')),
    CONSTRAINT ck_years_dates CHECK (end_date > start_date)
);
-- At most one ACTIVE year per school, enforced by the database, not only by the service.
CREATE UNIQUE INDEX uq_one_active_year ON academic_years (organization_id) WHERE status = 'ACTIVE';

CREATE TABLE terms (
    id               BIGSERIAL   PRIMARY KEY,
    organization_id  BIGINT      NOT NULL,
    academic_year_id BIGINT      NOT NULL REFERENCES academic_years (id),
    name             VARCHAR(50) NOT NULL,
    start_date       DATE        NOT NULL,
    end_date         DATE        NOT NULL,
    status           VARCHAR(10) NOT NULL DEFAULT 'OPEN',
    closed_at        TIMESTAMP,
    created_at       TIMESTAMP   NOT NULL DEFAULT now(),
    CONSTRAINT uq_terms_year_name UNIQUE (academic_year_id, name),
    CONSTRAINT ck_terms_status CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_terms_dates CHECK (end_date > start_date)
);
CREATE INDEX idx_terms_year ON terms (academic_year_id);

CREATE TABLE school_classes (
    id                  BIGSERIAL    PRIMARY KEY,
    organization_id     BIGINT       NOT NULL,
    academic_year_id    BIGINT       NOT NULL REFERENCES academic_years (id),
    level_id            BIGINT       NOT NULL REFERENCES levels (id),
    branch_id           BIGINT,
    name                VARCHAR(100) NOT NULL,
    capacity            INT          NOT NULL,
    homeroom_teacher_id BIGINT,
    status              VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',
    created_at          TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_classes_year_name UNIQUE (organization_id, academic_year_id, name),
    CONSTRAINT ck_classes_capacity CHECK (capacity > 0),
    CONSTRAINT ck_classes_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);
CREATE INDEX idx_classes_org_year ON school_classes (organization_id, academic_year_id);

CREATE TABLE class_subjects (
    id              BIGSERIAL    PRIMARY KEY,
    organization_id BIGINT       NOT NULL,
    class_id        BIGINT       NOT NULL REFERENCES school_classes (id),
    subject_id      BIGINT       NOT NULL REFERENCES subjects (id),
    teacher_id      BIGINT       NOT NULL,
    weekly_hours    NUMERIC(4,1) NOT NULL DEFAULT 1.0,
    coefficient     NUMERIC(4,2) NOT NULL DEFAULT 1.00,
    course_id       BIGINT       NOT NULL REFERENCES courses (id),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uq_class_subject UNIQUE (class_id, subject_id),
    CONSTRAINT ck_class_subjects_hours CHECK (weekly_hours > 0),
    CONSTRAINT ck_class_subjects_coefficient CHECK (coefficient > 0)
);
CREATE INDEX idx_class_subjects_teacher ON class_subjects (organization_id, teacher_id);

CREATE TABLE teacher_subjects (
    id              BIGSERIAL PRIMARY KEY,
    organization_id BIGINT    NOT NULL,
    teacher_id      BIGINT    NOT NULL,
    subject_id      BIGINT    NOT NULL REFERENCES subjects (id),
    created_at      TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_teacher_subject UNIQUE (teacher_id, subject_id)
);

CREATE TABLE class_enrollments (
    id               BIGSERIAL   PRIMARY KEY,
    organization_id  BIGINT      NOT NULL,
    class_id         BIGINT      NOT NULL REFERENCES school_classes (id),
    student_id       BIGINT      NOT NULL,
    academic_year_id BIGINT      NOT NULL REFERENCES academic_years (id),
    status           VARCHAR(12) NOT NULL DEFAULT 'ACTIVE',
    enrolled_at      TIMESTAMP   NOT NULL DEFAULT now(),
    ended_at         TIMESTAMP,
    CONSTRAINT ck_class_enrollments_status CHECK (status IN ('ACTIVE', 'TRANSFERRED', 'WITHDRAWN'))
);
-- One class per student per academic year: a second ACTIVE placement is impossible, whatever the code does.
CREATE UNIQUE INDEX uq_one_class_per_student_year ON class_enrollments (organization_id, student_id, academic_year_id)
    WHERE status = 'ACTIVE';
CREATE INDEX idx_class_enrollments_class ON class_enrollments (class_id, status);

-- The uniform audit trail every service keeps (Phase 26). Append-only by discipline; excluded from RLS like the others.
CREATE TABLE audit_log (
    id              BIGSERIAL     PRIMARY KEY,
    organization_id BIGINT,
    actor_user_id   BIGINT,
    actor_role      VARCHAR(20),
    action          VARCHAR(80)   NOT NULL,
    entity_type     VARCHAR(60)   NOT NULL,
    entity_id       VARCHAR(64),
    summary         VARCHAR(1000),
    reason          VARCHAR(1000),
    at              TIMESTAMP     NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_org_at ON audit_log (organization_id, at DESC);

DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['levels', 'subjects', 'academic_years', 'terms', 'school_classes', 'class_subjects',
                             'teacher_subjects', 'class_enrollments'] LOOP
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
