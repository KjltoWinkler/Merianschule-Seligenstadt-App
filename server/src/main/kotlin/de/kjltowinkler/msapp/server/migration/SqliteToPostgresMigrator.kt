package de.kjltowinkler.msapp.server.migration

import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/**
 * Idempotentes ETL-Tool zur einmaligen Datenmigration von SQLite (schools.db + Pro-Schule-.db-Dateien)
 * nach PostgreSQL mit nativen BOOLEAN-Spalten und aktivem RLS-Kontext.
 *
 * Aufruf (nachdem DATABASE_URL, DB_USER, DB_PASSWORD und optional DATA_DIR gesetzt sind):
 *   java -cp <server-classpath> de.kjltowinkler.msapp.server.migration.SqliteToPostgresMigratorKt [dataDir]
 */
object SqliteToPostgresMigrator {

    private data class ColumnSpec(
        val name: String,
        val isBoolean: Boolean = false,
        val defaultValue: Any? = null
    )

    private data class TableSpec(
        val name: String,
        val pkColumns: List<String>,
        val columns: List<ColumnSpec>
    )

    private val tenantTables = listOf(
        TableSpec(
            name = "users",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("username"), ColumnSpec("email"),
                ColumnSpec("password_hash"), ColumnSpec("password_salt"),
                ColumnSpec("full_name"), ColumnSpec("class_name"), ColumnSpec("school_type"),
                ColumnSpec("class_teacher"), ColumnSpec("avatar_type"),
                ColumnSpec("avatar_color_hex"), ColumnSpec("avatar_url"), ColumnSpec("student_id"),
                ColumnSpec("role", defaultValue = "USER"),
                ColumnSpec("has_custom_password", isBoolean = true, defaultValue = true),
                ColumnSpec("initial_password"),
                ColumnSpec("is_two_factor_enabled", isBoolean = true, defaultValue = false),
                ColumnSpec("two_factor_secret"), ColumnSpec("two_factor_temp_secret"),
                ColumnSpec("created_at", defaultValue = 0L), ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "task_lists",
            pkColumns = listOf("school_id", "id", "user_id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("user_id"), ColumnSpec("title"),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "tasks",
            pkColumns = listOf("school_id", "id", "user_id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("user_id"), ColumnSpec("list_id"),
                ColumnSpec("title"), ColumnSpec("description", defaultValue = ""),
                ColumnSpec("subject", defaultValue = ""), ColumnSpec("due_date", defaultValue = ""),
                ColumnSpec("due_time", defaultValue = ""),
                ColumnSpec("is_completed", isBoolean = true, defaultValue = false),
                ColumnSpec("completed_date", defaultValue = ""), ColumnSpec("created_date", defaultValue = ""),
                ColumnSpec("deadline_date", defaultValue = ""),
                ColumnSpec("is_starred", isBoolean = true, defaultValue = false),
                ColumnSpec("is_school_task", isBoolean = true, defaultValue = false),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "shared_task_lists",
            pkColumns = listOf("school_id", "list_id"),
            columns = listOf(
                ColumnSpec("list_id"), ColumnSpec("owner_id"), ColumnSpec("share_token"),
                ColumnSpec("privacy_mode", defaultValue = "RESTRICTED"),
                ColumnSpec("link_role", defaultValue = "VIEWER"),
                ColumnSpec("created_at", defaultValue = 0L), ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "shared_task_list_members",
            pkColumns = listOf("school_id", "list_id", "user_id"),
            columns = listOf(
                ColumnSpec("list_id"), ColumnSpec("user_id"),
                ColumnSpec("role", defaultValue = "VIEWER"),
                ColumnSpec("added_at", defaultValue = 0L),
                ColumnSpec("status", defaultValue = "ACCEPTED")
            )
        ),
        TableSpec(
            name = "substitutions",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("date"), ColumnSpec("day_label"), ColumnSpec("period"),
                ColumnSpec("subject"), ColumnSpec("class_name"), ColumnSpec("type"),
                ColumnSpec("details"), ColumnSpec("room_info"), ColumnSpec("time"),
                ColumnSpec("is_new", isBoolean = true, defaultValue = false),
                ColumnSpec("is_marked", isBoolean = true, defaultValue = false),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "timetables",
            pkColumns = listOf("school_id", "class_name", "day_id"),
            columns = listOf(
                ColumnSpec("class_name"), ColumnSpec("day_id"), ColumnSpec("lessons_json"),
                ColumnSpec("valid_for", defaultValue = ""), ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "user_courses",
            pkColumns = listOf("school_id", "id", "user_id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("user_id"), ColumnSpec("subject"),
                ColumnSpec("teacher", defaultValue = ""), ColumnSpec("name", defaultValue = ""),
                ColumnSpec("room", defaultValue = ""),
                ColumnSpec("is_custom", isBoolean = true, defaultValue = false),
                ColumnSpec("target_classes_json", defaultValue = "[]"),
                ColumnSpec("category", defaultValue = ""),
                ColumnSpec("week_parity", defaultValue = "ALL"),
                ColumnSpec("group_label", defaultValue = ""),
                ColumnSpec("schedules_json", defaultValue = "[]"),
                ColumnSpec("catalog_course_id", defaultValue = ""),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "school_courses",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("subject"), ColumnSpec("name", defaultValue = ""),
                ColumnSpec("category", defaultValue = "WPU"), ColumnSpec("teacher", defaultValue = ""),
                ColumnSpec("room", defaultValue = ""), ColumnSpec("target_classes_json", defaultValue = "[]"),
                ColumnSpec("week_parity", defaultValue = "ALL"), ColumnSpec("group_label", defaultValue = ""),
                ColumnSpec("schedules_json", defaultValue = "[]"), ColumnSpec("description", defaultValue = ""),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "server_metadata",
            pkColumns = listOf("school_id", "key"),
            columns = listOf(ColumnSpec("key"), ColumnSpec("value"), ColumnSpec("updated_at", defaultValue = 0L))
        ),
        TableSpec(
            name = "school_tasks",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("title"), ColumnSpec("description", defaultValue = ""),
                ColumnSpec("subject", defaultValue = ""), ColumnSpec("due_date", defaultValue = ""),
                ColumnSpec("due_time", defaultValue = ""), ColumnSpec("deadline_date", defaultValue = ""),
                ColumnSpec("created_date", defaultValue = ""), ColumnSpec("target_class", defaultValue = "09AR"),
                ColumnSpec("creator_name", defaultValue = "Lehrkraft"), ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "user_settings",
            pkColumns = listOf("school_id", "user_id"),
            columns = listOf(ColumnSpec("user_id"), ColumnSpec("settings_json"), ColumnSpec("updated_at", defaultValue = 0L))
        ),
        TableSpec(
            name = "news_items",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("title"), ColumnSpec("description"), ColumnSpec("image_url"),
                ColumnSpec("type", defaultValue = "NEWS"), ColumnSpec("date_text", defaultValue = ""),
                ColumnSpec("timestamp", defaultValue = 0L), ColumnSpec("author", defaultValue = "Schulleitung"),
                ColumnSpec("is_featured", isBoolean = true, defaultValue = true),
                ColumnSpec("created_at", defaultValue = 0L), ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "exams",
            pkColumns = listOf("school_id", "id", "user_id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("user_id"), ColumnSpec("subject", defaultValue = ""),
                ColumnSpec("title"), ColumnSpec("description", defaultValue = ""),
                ColumnSpec("date", defaultValue = ""), ColumnSpec("time", defaultValue = ""),
                ColumnSpec("room", defaultValue = ""), ColumnSpec("grade", defaultValue = ""),
                ColumnSpec("is_class_exam", isBoolean = true, defaultValue = false),
                ColumnSpec("target_class", defaultValue = ""), ColumnSpec("creator_name", defaultValue = ""),
                ColumnSpec("reminder_days_before", defaultValue = 3),
                ColumnSpec("is_starred", isBoolean = true, defaultValue = false),
                ColumnSpec("is_archived", isBoolean = true, defaultValue = false),
                ColumnSpec("updated_at", defaultValue = 0L)
            )
        ),
        TableSpec(
            name = "school_exams",
            pkColumns = listOf("school_id", "id"),
            columns = listOf(
                ColumnSpec("id"), ColumnSpec("subject", defaultValue = ""), ColumnSpec("title"),
                ColumnSpec("description", defaultValue = ""), ColumnSpec("date", defaultValue = ""),
                ColumnSpec("time", defaultValue = ""), ColumnSpec("room", defaultValue = ""),
                ColumnSpec("target_class", defaultValue = "09AR"),
                ColumnSpec("target_course_id", defaultValue = ""),
                ColumnSpec("target_course_name", defaultValue = ""),
                ColumnSpec("creator_name", defaultValue = "Lehrkraft"), ColumnSpec("updated_at", defaultValue = 0L)
            )
        )
    )

    private fun readSqliteColumns(conn: Connection, tableName: String): Set<String> {
        val cols = mutableSetOf<String>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info($tableName);").use { rs ->
                while (rs.next()) cols.add(rs.getString("name").lowercase())
            }
        }
        return cols
    }

    private fun bindValue(ps: PreparedStatement, index: Int, rs: ResultSet, col: ColumnSpec, hasColumn: Boolean) {
        if (!hasColumn) {
            if (col.isBoolean) ps.setBoolean(index, (col.defaultValue as? Boolean) ?: false)
            else ps.setObject(index, col.defaultValue)
            return
        }
        val raw = rs.getObject(col.name)
        if (raw == null) {
            if (col.isBoolean) ps.setBoolean(index, (col.defaultValue as? Boolean) ?: false)
            else ps.setObject(index, col.defaultValue)
            return
        }
        if (col.isBoolean) {
            val boolVal = when (raw) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) || raw == "1"
                else -> false
            }
            ps.setBoolean(index, boolVal)
        } else {
            ps.setObject(index, raw)
        }
    }

    fun migrate(dataDir: File) {
        require(dataDir.exists() && dataDir.isDirectory) { "Datenverzeichnis existiert nicht: ${dataDir.absolutePath}" }
        Class.forName("org.sqlite.JDBC")
        Class.forName("org.postgresql.Driver")

        // 1. Flyway-Migration sicherstellen
        DatabaseFactory.runMigrations()

        val pgCreds = DatabaseFactory.parseJdbcCredentials(
            rawUrl = ServerConfig.databaseUrl,
            fallbackUser = ServerConfig.dbUser,
            fallbackPassword = ServerConfig.dbPassword
        )

        val schoolsDbFile = File(dataDir, "schools.db")
        val schoolIds = mutableListOf<String>()

        DriverManager.getConnection(pgCreds.jdbcUrl, pgCreds.user, pgCreds.password).use { pgConn ->
            pgConn.autoCommit = false

            // 2. Schulen aus schools.db übernehmen (falls vorhanden)
            if (schoolsDbFile.exists()) {
                pgConn.prepareStatement("SELECT set_config('app.is_registry_admin', 'true', true);").use { it.execute() }
                DriverManager.getConnection("jdbc:sqlite:${schoolsDbFile.absolutePath}").use { sqliteConn ->
                    val cols = readSqliteColumns(sqliteConn, "schools")
                    if (cols.isNotEmpty()) {
                        val insertSchoolSql = """
                            INSERT INTO schools (id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                            ON CONFLICT (id) DO NOTHING;
                        """.trimIndent()
                        sqliteConn.createStatement().use { sStmt ->
                            sStmt.executeQuery("SELECT * FROM schools;").use { rs ->
                                pgConn.prepareStatement(insertSchoolSql).use { pStmt ->
                                    while (rs.next()) {
                                        val sId = rs.getString("id")
                                        schoolIds.add(sId)
                                        pStmt.setString(1, sId)
                                        pStmt.setString(2, rs.getString("name"))
                                        pStmt.setString(3, rs.getString("short_name") ?: "")
                                        pStmt.setString(4, rs.getString("city") ?: "")
                                        pStmt.setString(5, rs.getString("school_types") ?: "")
                                        pStmt.setString(6, rs.getString("schulportal_id") ?: "")
                                        pStmt.setBoolean(7, rs.getInt("is_default") == 1)
                                        pStmt.setLong(8, rs.getLong("created_at"))
                                        pStmt.setLong(9, rs.getLong("updated_at"))
                                        pStmt.addBatch()
                                    }
                                    pStmt.executeBatch()
                                }
                            }
                        }
                    }
                }
                pgConn.commit()
            }

            if (schoolIds.isEmpty()) schoolIds.add("merianschule")

            // 3. Pro Schule alle 15 Mandanten-Tabellen im RLS-Kontext migrieren
            for (schoolId in schoolIds) {
                val sqliteFile = if (schoolId == "merianschule") {
                    File(dataDir, "merianschule.db")
                } else {
                    File(dataDir, "schools/$schoolId/school.db")
                }
                if (!sqliteFile.exists()) {
                    println("[SKIP] Keine SQLite-Datei für Schule '$schoolId' gefunden: ${sqliteFile.absolutePath}")
                    continue
                }

                println("=== Migriere Schule '$schoolId' aus ${sqliteFile.name} ===")
                pgConn.prepareStatement("SELECT set_config('app.school_id', ?, true);").use { ps ->
                    ps.setString(1, schoolId)
                    ps.execute()
                }

                DriverManager.getConnection("jdbc:sqlite:${sqliteFile.absolutePath}").use { sqliteConn ->
                    for (table in tenantTables) {
                        val existingCols = readSqliteColumns(sqliteConn, table.name)
                        if (existingCols.isEmpty()) continue

                        val colNames = listOf("school_id") + table.columns.map { it.name }
                        val placeholders = colNames.joinToString(", ") { "?" }
                        val pkClause = table.pkColumns.joinToString(", ")
                        val insertSql = """
                            INSERT INTO ${table.name} (${colNames.joinToString(", ")})
                            VALUES ($placeholders)
                            ON CONFLICT ($pkClause) DO NOTHING;
                        """.trimIndent()

                        var sourceCount = 0
                        sqliteConn.createStatement().use { sStmt ->
                            sStmt.executeQuery("SELECT * FROM ${table.name};").use { rs ->
                                pgConn.prepareStatement(insertSql).use { pStmt ->
                                    while (rs.next()) {
                                        sourceCount++
                                        pStmt.setString(1, schoolId)
                                        table.columns.forEachIndexed { idx, col ->
                                            bindValue(pStmt, idx + 2, rs, col, col.name.lowercase() in existingCols)
                                        }
                                        pStmt.addBatch()
                                        if (sourceCount % 500 == 0) pStmt.executeBatch()
                                    }
                                    pStmt.executeBatch()
                                }
                            }
                        }

                        val targetCount = pgConn.createStatement().use { stmt ->
                            stmt.executeQuery("SELECT COUNT(*) FROM ${table.name};").use { rs ->
                                if (rs.next()) rs.getInt(1) else 0
                            }
                        }
                        println("  - ${table.name}: SQLite=$sourceCount -> Postgres=$targetCount")
                    }
                }
                pgConn.commit()
            }
        }
        println("=== SQLite -> PostgreSQL Migration abgeschlossen ===")
    }
}

fun main(args: Array<String>) {
    val dataDir = File(args.firstOrNull() ?: ServerConfig.dataDir)
    SqliteToPostgresMigrator.migrate(dataDir)
}
