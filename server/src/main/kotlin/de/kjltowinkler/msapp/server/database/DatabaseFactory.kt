package de.kjltowinkler.msapp.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.kjltowinkler.msapp.server.config.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.util.concurrent.ConcurrentHashMap

object DatabaseFactory {
    private val dataSources = ConcurrentHashMap<String, HikariDataSource>()

    fun init() {
        ServerConfig.ensureDataDirectory()
        ServerConfig.ensureAvatarsDirectory()
        ServerConfig.ensureNewsImagesDirectory()

        SchoolManager.initRegistry()
        initSchool(SchoolManager.DEFAULT_SCHOOL_ID, seedNews = true)
    }

    @Synchronized
    fun initSchool(schoolId: String, seedNews: Boolean = false): HikariDataSource {
        val paths = SchoolManager.getPaths(schoolId)
        SchoolManager.ensureSchoolDirectories(schoolId)

        val existing = dataSources[schoolId]
        if (existing != null && !existing.isClosed) {
            if (existing.jdbcUrl == "jdbc:sqlite:${paths.dbPath}") {
                return existing
            }
            existing.close()
            dataSources.remove(schoolId)
        }

        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:${paths.dbPath}"
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 10
            isAutoCommit = true
            transactionIsolation = "TRANSACTION_SERIALIZABLE"
            poolName = "NotesPlusSQLitePool-$schoolId"
        }

        val ds = HikariDataSource(config)
        dataSources[schoolId] = ds

        ds.connection.use { conn ->
            initSchema(conn)
        }

        if (seedNews) {
            kotlinx.coroutines.runBlocking {
                withSchool(schoolId) {
                    de.kjltowinkler.msapp.server.repository.NewsServerRepository.seedInitialNewsIfEmpty()
                }
            }
        }
        return ds
    }

    @Synchronized
    fun closeSchool(schoolId: String) {
        dataSources.remove(schoolId)?.let { ds ->
            if (!ds.isClosed) ds.close()
        }
    }

    private fun initSchema(conn: Connection) {
        conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA journal_mode = WAL;")
                stmt.execute("PRAGMA busy_timeout = 5000;")
                stmt.execute("PRAGMA foreign_keys = ON;")

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        id TEXT PRIMARY KEY,
                        username TEXT NOT NULL UNIQUE COLLATE NOCASE,
                        email TEXT NOT NULL UNIQUE COLLATE NOCASE,
                        password_hash TEXT NOT NULL,
                        password_salt TEXT NOT NULL,
                        full_name TEXT NOT NULL,
                        class_name TEXT NOT NULL,
                        school_type TEXT NOT NULL,
                        class_teacher TEXT NOT NULL,
                        avatar_type TEXT NOT NULL,
                        avatar_color_hex INTEGER NOT NULL,
                        avatar_url TEXT,
                        student_id TEXT UNIQUE,
                        role TEXT NOT NULL DEFAULT 'USER',
                        has_custom_password INTEGER NOT NULL DEFAULT 1,
                        initial_password TEXT,
                        is_two_factor_enabled INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN has_custom_password INTEGER NOT NULL DEFAULT 1;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN initial_password TEXT;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN is_two_factor_enabled INTEGER NOT NULL DEFAULT 0;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN two_factor_secret TEXT;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN two_factor_temp_secret TEXT;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN student_id TEXT;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("ALTER TABLE users ADD COLUMN avatar_url TEXT;")
                } catch (_: Exception) {}

                try {
                    stmt.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_student_id ON users(student_id);")
                } catch (_: Exception) {}

                try {
                    val usersWithoutId = mutableListOf<Pair<String, String>>()
                    conn.prepareStatement("SELECT id, username FROM users WHERE student_id IS NULL OR student_id = ''").use { pStmt ->
                        pStmt.executeQuery().use { rs ->
                            while (rs.next()) {
                                val uId = rs.getString("id")
                                val uName = rs.getString("username")
                                usersWithoutId.add(uId to uName)
                            }
                        }
                    }
                    for ((uId, uName) in usersWithoutId) {
                        val genId = when (uName.lowercase()) {
                            "admin" -> "#100001"
                            "sebastian.wagner" -> "#104829"
                            else -> "#" + (100000 + (Math.random() * 900000).toInt())
                        }
                        conn.prepareStatement("UPDATE users SET student_id = ? WHERE id = ?").use { uStmt ->
                            uStmt.setString(1, genId)
                            uStmt.setString(2, uId)
                            uStmt.executeUpdate()
                        }
                    }
                } catch (_: Exception) {}

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS task_lists (
                        id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        title TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (id, user_id),
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS tasks (
                        id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        list_id TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        subject TEXT NOT NULL DEFAULT '',
                        due_date TEXT NOT NULL DEFAULT '',
                        due_time TEXT NOT NULL DEFAULT '',
                        is_completed INTEGER NOT NULL DEFAULT 0,
                        completed_date TEXT NOT NULL DEFAULT '',
                        created_date TEXT NOT NULL DEFAULT '',
                        deadline_date TEXT NOT NULL DEFAULT '',
                        is_starred INTEGER NOT NULL DEFAULT 0,
                        is_school_task INTEGER NOT NULL DEFAULT 0,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (id, user_id),
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS shared_task_lists (
                        list_id TEXT NOT NULL,
                        owner_id TEXT NOT NULL,
                        share_token TEXT NOT NULL UNIQUE,
                        privacy_mode TEXT NOT NULL DEFAULT 'RESTRICTED',
                        link_role TEXT NOT NULL DEFAULT 'VIEWER',
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (list_id),
                        FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS shared_task_list_members (
                        list_id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        role TEXT NOT NULL DEFAULT 'VIEWER',
                        added_at INTEGER NOT NULL,
                        status TEXT NOT NULL DEFAULT 'ACCEPTED',
                        PRIMARY KEY (list_id, user_id),
                        FOREIGN KEY (list_id) REFERENCES shared_task_lists(list_id) ON DELETE CASCADE,
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                try {
                    stmt.execute("ALTER TABLE shared_task_list_members ADD COLUMN status TEXT NOT NULL DEFAULT 'ACCEPTED';")
                } catch (_: Exception) {}

                // Bereinige eventuell vorhandene Alt-Sample-Aufgaben (z. B. "sample_1" bis "sample_6")
                try {
                    stmt.execute("DELETE FROM tasks WHERE id LIKE 'sample_%';")
                } catch (_: Exception) {}

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS substitutions (
                        id TEXT PRIMARY KEY,
                        date TEXT NOT NULL,
                        day_label TEXT NOT NULL,
                        period TEXT NOT NULL,
                        subject TEXT NOT NULL,
                        class_name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        details TEXT NOT NULL,
                        room_info TEXT NOT NULL,
                        time TEXT NOT NULL,
                        is_new INTEGER NOT NULL DEFAULT 0,
                        is_marked INTEGER NOT NULL DEFAULT 0,
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS timetables (
                        class_name TEXT NOT NULL,
                        day_id TEXT NOT NULL,
                        lessons_json TEXT NOT NULL,
                        valid_for TEXT NOT NULL DEFAULT '',
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (class_name, day_id)
                    );
                """.trimIndent())

                try {
                    stmt.execute("ALTER TABLE timetables ADD COLUMN valid_for TEXT NOT NULL DEFAULT '';")
                } catch (_: Exception) {}

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS user_courses (
                        id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        subject TEXT NOT NULL,
                        teacher TEXT NOT NULL DEFAULT '',
                        name TEXT NOT NULL DEFAULT '',
                        room TEXT NOT NULL DEFAULT '',
                        is_custom INTEGER NOT NULL DEFAULT 0,
                        target_classes_json TEXT NOT NULL DEFAULT '[]',
                        category TEXT NOT NULL DEFAULT '',
                        week_parity TEXT NOT NULL DEFAULT 'ALL',
                        group_label TEXT NOT NULL DEFAULT '',
                        schedules_json TEXT NOT NULL DEFAULT '[]',
                        catalog_course_id TEXT NOT NULL DEFAULT '',
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (id, user_id),
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                listOf(
                    "ALTER TABLE user_courses ADD COLUMN target_classes_json TEXT NOT NULL DEFAULT '[]';",
                    "ALTER TABLE user_courses ADD COLUMN category TEXT NOT NULL DEFAULT '';",
                    "ALTER TABLE user_courses ADD COLUMN week_parity TEXT NOT NULL DEFAULT 'ALL';",
                    "ALTER TABLE user_courses ADD COLUMN group_label TEXT NOT NULL DEFAULT '';",
                    "ALTER TABLE user_courses ADD COLUMN schedules_json TEXT NOT NULL DEFAULT '[]';",
                    "ALTER TABLE user_courses ADD COLUMN catalog_course_id TEXT NOT NULL DEFAULT '';"
                ).forEach { alterSql ->
                    try { stmt.execute(alterSql) } catch (_: Exception) {}
                }

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS school_courses (
                        id TEXT PRIMARY KEY,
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
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                listOf(
                    "ALTER TABLE school_exams ADD COLUMN target_course_id TEXT NOT NULL DEFAULT '';",
                    "ALTER TABLE school_exams ADD COLUMN target_course_name TEXT NOT NULL DEFAULT '';"
                ).forEach { alterSql ->
                    try { stmt.execute(alterSql) } catch (_: Exception) {}
                }

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS server_metadata (
                        key TEXT PRIMARY KEY,
                        value TEXT NOT NULL,
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS school_tasks (
                        id TEXT PRIMARY KEY,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        subject TEXT NOT NULL DEFAULT '',
                        due_date TEXT NOT NULL DEFAULT '',
                        due_time TEXT NOT NULL DEFAULT '',
                        deadline_date TEXT NOT NULL DEFAULT '',
                        created_date TEXT NOT NULL DEFAULT '',
                        target_class TEXT NOT NULL DEFAULT '09AR',
                        creator_name TEXT NOT NULL DEFAULT 'Lehrkraft',
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS user_settings (
                        user_id TEXT PRIMARY KEY,
                        settings_json TEXT NOT NULL,
                        updated_at INTEGER NOT NULL,
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS news_items (
                        id TEXT PRIMARY KEY,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        image_url TEXT,
                        type TEXT NOT NULL DEFAULT 'NEWS',
                        date_text TEXT NOT NULL DEFAULT '',
                        timestamp INTEGER NOT NULL DEFAULT 0,
                        author TEXT NOT NULL DEFAULT 'Schulleitung',
                        is_featured INTEGER NOT NULL DEFAULT 1,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS exams (
                        id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        subject TEXT NOT NULL DEFAULT '',
                        title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        date TEXT NOT NULL DEFAULT '',
                        time TEXT NOT NULL DEFAULT '',
                        room TEXT NOT NULL DEFAULT '',
                        grade TEXT NOT NULL DEFAULT '',
                        is_class_exam INTEGER NOT NULL DEFAULT 0,
                        target_class TEXT NOT NULL DEFAULT '',
                        creator_name TEXT NOT NULL DEFAULT '',
                        reminder_days_before INTEGER NOT NULL DEFAULT 3,
                        is_starred INTEGER NOT NULL DEFAULT 0,
                        is_archived INTEGER NOT NULL DEFAULT 0,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY (id, user_id),
                        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                    );
                """.trimIndent())

                try {
                    stmt.execute("ALTER TABLE exams ADD COLUMN is_starred INTEGER NOT NULL DEFAULT 0;")
                } catch (_: Exception) {}
                try {
                    stmt.execute("ALTER TABLE exams ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0;")
                } catch (_: Exception) {}

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS school_exams (
                        id TEXT PRIMARY KEY,
                        subject TEXT NOT NULL DEFAULT '',
                        title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        date TEXT NOT NULL DEFAULT '',
                        time TEXT NOT NULL DEFAULT '',
                        room TEXT NOT NULL DEFAULT '',
                        target_class TEXT NOT NULL DEFAULT '09AR',
                        creator_name TEXT NOT NULL DEFAULT 'Lehrkraft',
                        updated_at INTEGER NOT NULL
                    );
                """.trimIndent())
        }
    }

    suspend fun <T> query(schoolId: String? = null, block: (Connection) -> T): T {
        val targetSchoolId = schoolId ?: currentSchoolId()
        return withContext(Dispatchers.IO) {
            val ds = dataSources[targetSchoolId] ?: initSchool(targetSchoolId, seedNews = false)
            ds.connection.use { conn ->
                block(conn)
            }
        }
    }
}
