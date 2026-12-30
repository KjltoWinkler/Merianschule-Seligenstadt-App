-- PostgreSQL-Migrationsschema V1 für Notes+ / Merianschule Seligenstadt App
-- Enthält: Native BOOLEANs, BIGINT-Timestamps, case-insensitive Unique-Indizes (ohne Extension-Pflicht!),
-- Composite-PKs mit führender school_id, führende school_id in allen Sekundärindizes
-- sowie strikte Row-Level Security (RLS) für alle Tabellen.

-- ============================================================================
-- 1. Zentrale Mandanten-Registry (schools)
-- ============================================================================
CREATE TABLE IF NOT EXISTS schools (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    short_name TEXT NOT NULL DEFAULT '',
    city TEXT NOT NULL DEFAULT '',
    school_types TEXT NOT NULL DEFAULT 'Hauptschule,Realschule,Gymnasium',
    schulportal_id TEXT NOT NULL DEFAULT '',
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

INSERT INTO schools (id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at)
VALUES (
    'merianschule',
    'Merianschule Seligenstadt',
    'Merianschule',
    'Seligenstadt',
    'Hauptschule,Realschule,Gymnasium',
    '4322',
    TRUE,
    (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT,
    (EXTRACT(EPOCH FROM NOW()) * 1000)::BIGINT
)
ON CONFLICT (id) DO NOTHING;

-- ============================================================================
-- 2. Mandanten-Tabellen (15 Tabellen, alle mit school_id als führender Key-Spalte)
-- ============================================================================

CREATE TABLE IF NOT EXISTS users (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    username TEXT NOT NULL,
    email TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    password_salt TEXT NOT NULL,
    full_name TEXT NOT NULL,
    class_name TEXT NOT NULL,
    school_type TEXT NOT NULL,
    class_teacher TEXT NOT NULL,
    avatar_type TEXT NOT NULL,
    avatar_color_hex BIGINT NOT NULL,
    avatar_url TEXT,
    student_id TEXT,
    role TEXT NOT NULL DEFAULT 'USER',
    has_custom_password BOOLEAN NOT NULL DEFAULT TRUE,
    initial_password TEXT,
    is_two_factor_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    two_factor_secret TEXT,
    two_factor_temp_secret TEXT,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id),
    UNIQUE (school_id, student_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_tenant_username_lower
    ON users (school_id, lower(username));
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_tenant_email_lower
    ON users (school_id, lower(email));

CREATE TABLE IF NOT EXISTS task_lists (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    title TEXT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id, user_id),
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS tasks (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    list_id TEXT NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    subject TEXT NOT NULL DEFAULT '',
    due_date TEXT NOT NULL DEFAULT '',
    due_time TEXT NOT NULL DEFAULT '',
    is_completed BOOLEAN NOT NULL DEFAULT FALSE,
    completed_date TEXT NOT NULL DEFAULT '',
    created_date TEXT NOT NULL DEFAULT '',
    deadline_date TEXT NOT NULL DEFAULT '',
    is_starred BOOLEAN NOT NULL DEFAULT FALSE,
    is_school_task BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id, user_id),
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS shared_task_lists (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    list_id TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    share_token TEXT NOT NULL UNIQUE,
    privacy_mode TEXT NOT NULL DEFAULT 'RESTRICTED',
    link_role TEXT NOT NULL DEFAULT 'VIEWER',
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, list_id),
    FOREIGN KEY (school_id, owner_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS shared_task_list_members (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    list_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    role TEXT NOT NULL DEFAULT 'VIEWER',
    added_at BIGINT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACCEPTED',
    PRIMARY KEY (school_id, list_id, user_id),
    FOREIGN KEY (school_id, list_id) REFERENCES shared_task_lists(school_id, list_id) ON DELETE CASCADE,
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS substitutions (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    date TEXT NOT NULL,
    day_label TEXT NOT NULL,
    period TEXT NOT NULL,
    subject TEXT NOT NULL,
    class_name TEXT NOT NULL,
    type TEXT NOT NULL,
    details TEXT NOT NULL,
    room_info TEXT NOT NULL,
    time TEXT NOT NULL,
    is_new BOOLEAN NOT NULL DEFAULT FALSE,
    is_marked BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id)
);

CREATE TABLE IF NOT EXISTS timetables (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    class_name TEXT NOT NULL,
    day_id TEXT NOT NULL,
    lessons_json TEXT NOT NULL,
    valid_for TEXT NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, class_name, day_id)
);

CREATE TABLE IF NOT EXISTS user_courses (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    subject TEXT NOT NULL,
    teacher TEXT NOT NULL DEFAULT '',
    name TEXT NOT NULL DEFAULT '',
    room TEXT NOT NULL DEFAULT '',
    is_custom BOOLEAN NOT NULL DEFAULT FALSE,
    target_classes_json TEXT NOT NULL DEFAULT '[]',
    category TEXT NOT NULL DEFAULT '',
    week_parity TEXT NOT NULL DEFAULT 'ALL',
    group_label TEXT NOT NULL DEFAULT '',
    schedules_json TEXT NOT NULL DEFAULT '[]',
    catalog_course_id TEXT NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id, user_id),
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS school_courses (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    subject TEXT NOT NULL,
    name TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT 'WPU',
    teacher TEXT NOT NULL DEFAULT '',
    room TEXT NOT NULL DEFAULT '',
    target_classes_json TEXT NOT NULL DEFAULT '[]',
    week_parity TEXT NOT NULL DEFAULT 'ALL',
    group_label TEXT NOT NULL DEFAULT '',
    schedules_json TEXT NOT NULL DEFAULT '[]',
    description TEXT NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id)
);

CREATE TABLE IF NOT EXISTS server_metadata (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    key TEXT NOT NULL,
    value TEXT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, key)
);

CREATE TABLE IF NOT EXISTS school_tasks (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    subject TEXT NOT NULL DEFAULT '',
    due_date TEXT NOT NULL DEFAULT '',
    due_time TEXT NOT NULL DEFAULT '',
    deadline_date TEXT NOT NULL DEFAULT '',
    created_date TEXT NOT NULL DEFAULT '',
    target_class TEXT NOT NULL DEFAULT '09AR',
    creator_name TEXT NOT NULL DEFAULT 'Lehrkraft',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id)
);

CREATE TABLE IF NOT EXISTS user_settings (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    user_id TEXT NOT NULL,
    settings_json TEXT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, user_id),
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS news_items (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL,
    image_url TEXT,
    type TEXT NOT NULL DEFAULT 'NEWS',
    date_text TEXT NOT NULL DEFAULT '',
    timestamp BIGINT NOT NULL DEFAULT 0,
    author TEXT NOT NULL DEFAULT 'Schulleitung',
    is_featured BOOLEAN NOT NULL DEFAULT TRUE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id)
);

CREATE TABLE IF NOT EXISTS exams (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    subject TEXT NOT NULL DEFAULT '',
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    date TEXT NOT NULL DEFAULT '',
    time TEXT NOT NULL DEFAULT '',
    room TEXT NOT NULL DEFAULT '',
    grade TEXT NOT NULL DEFAULT '',
    is_class_exam BOOLEAN NOT NULL DEFAULT FALSE,
    target_class TEXT NOT NULL DEFAULT '',
    creator_name TEXT NOT NULL DEFAULT '',
    reminder_days_before INTEGER NOT NULL DEFAULT 3,
    is_starred BOOLEAN NOT NULL DEFAULT FALSE,
    is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id, user_id),
    FOREIGN KEY (school_id, user_id) REFERENCES users(school_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS school_exams (
    school_id TEXT NOT NULL DEFAULT current_setting('app.school_id') REFERENCES schools(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    subject TEXT NOT NULL DEFAULT '',
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    date TEXT NOT NULL DEFAULT '',
    time TEXT NOT NULL DEFAULT '',
    room TEXT NOT NULL DEFAULT '',
    target_class TEXT NOT NULL DEFAULT '09AR',
    target_course_id TEXT NOT NULL DEFAULT '',
    target_course_name TEXT NOT NULL DEFAULT '',
    creator_name TEXT NOT NULL DEFAULT 'Lehrkraft',
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (school_id, id)
);

-- ============================================================================
-- 3. Sekundäre Indizes (immer mit school_id als erster Spalte für RLS-Index-Scans)
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_tasks_tenant_user_completed_updated
    ON tasks (school_id, user_id, is_completed, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_tasks_tenant_list_school
    ON tasks (school_id, list_id, is_school_task);
CREATE INDEX IF NOT EXISTS idx_shared_members_tenant_user_status
    ON shared_task_list_members (school_id, user_id, status);
CREATE INDEX IF NOT EXISTS idx_shared_lists_tenant_owner
    ON shared_task_lists (school_id, owner_id);
CREATE INDEX IF NOT EXISTS idx_substitutions_tenant_date_period
    ON substitutions (school_id, date, period);
CREATE INDEX IF NOT EXISTS idx_substitutions_tenant_class_lower
    ON substitutions (school_id, lower(class_name));
CREATE INDEX IF NOT EXISTS idx_timetables_tenant_class_lower
    ON timetables (school_id, lower(class_name));
CREATE INDEX IF NOT EXISTS idx_exams_tenant_user_date_updated
    ON exams (school_id, user_id, date, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_exams_tenant_id_class_exam
    ON exams (school_id, id, is_class_exam);
CREATE INDEX IF NOT EXISTS idx_school_exams_tenant_target_lower
    ON school_exams (school_id, lower(target_class));
CREATE INDEX IF NOT EXISTS idx_school_tasks_tenant_target_lower
    ON school_tasks (school_id, lower(target_class));
CREATE INDEX IF NOT EXISTS idx_user_courses_tenant_user_subject
    ON user_courses (school_id, user_id, subject);
CREATE INDEX IF NOT EXISTS idx_news_tenant_featured_ts
    ON news_items (school_id, is_featured DESC, timestamp DESC, created_at DESC);

-- ============================================================================
-- 4. Row-Level Security (RLS) – strikte, fail-closed Mandantenisolierung
-- ============================================================================
ALTER TABLE schools ENABLE ROW LEVEL SECURITY;
ALTER TABLE schools FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS schools_read_all ON schools;
DROP POLICY IF EXISTS schools_admin_write ON schools;

CREATE POLICY schools_read_all ON schools
    FOR SELECT
    USING (true);

CREATE POLICY schools_admin_insert ON schools
    FOR INSERT
    WITH CHECK (current_setting('app.is_registry_admin', true) = 'true');

CREATE POLICY schools_admin_update ON schools
    FOR UPDATE
    USING (current_setting('app.is_registry_admin', true) = 'true')
    WITH CHECK (current_setting('app.is_registry_admin', true) = 'true');

CREATE POLICY schools_admin_delete ON schools
    FOR DELETE
    USING (current_setting('app.is_registry_admin', true) = 'true');

DO $$
DECLARE
    tbl TEXT;
    tenant_tables TEXT[] := ARRAY[
        'users',
        'task_lists',
        'tasks',
        'shared_task_lists',
        'shared_task_list_members',
        'substitutions',
        'timetables',
        'user_courses',
        'school_courses',
        'server_metadata',
        'school_tasks',
        'user_settings',
        'news_items',
        'exams',
        'school_exams'
    ];
BEGIN
    FOREACH tbl IN ARRAY tenant_tables LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY;', tbl);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY;', tbl);

        EXECUTE format('DROP POLICY IF EXISTS %I_tenant_select ON %I;', tbl, tbl);
        EXECUTE format('DROP POLICY IF EXISTS %I_tenant_insert ON %I;', tbl, tbl);
        EXECUTE format('DROP POLICY IF EXISTS %I_tenant_update ON %I;', tbl, tbl);
        EXECUTE format('DROP POLICY IF EXISTS %I_tenant_delete ON %I;', tbl, tbl);

        EXECUTE format($p$
            CREATE POLICY %I_tenant_select ON %I
                FOR SELECT
                USING (school_id = current_setting('app.school_id', true));
        $p$, tbl, tbl);

        EXECUTE format($p$
            CREATE POLICY %I_tenant_insert ON %I
                FOR INSERT
                WITH CHECK (
                    school_id = current_setting('app.school_id', true)
                    AND current_setting('app.school_id', true) IS NOT NULL
                    AND current_setting('app.school_id', true) <> ''
                );
        $p$, tbl, tbl);

        EXECUTE format($p$
            CREATE POLICY %I_tenant_update ON %I
                FOR UPDATE
                USING (school_id = current_setting('app.school_id', true))
                WITH CHECK (school_id = current_setting('app.school_id', true));
        $p$, tbl, tbl);

        EXECUTE format($p$
            CREATE POLICY %I_tenant_delete ON %I
                FOR DELETE
                USING (school_id = current_setting('app.school_id', true));
        $p$, tbl, tbl);
    END LOOP;
END $$;
