package de.kjltowinkler.msapp.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.kjltowinkler.msapp.server.config.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.sql.Connection
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

class SchoolContext(val schoolId: String) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<SchoolContext>
}

suspend fun currentSchoolId(): String =
    coroutineContext[SchoolContext]?.schoolId ?: SchoolManager.DEFAULT_SCHOOL_ID

suspend fun <T> withSchool(schoolId: String, block: suspend () -> T): T =
    withContext(SchoolContext(schoolId)) { block() }

@Serializable
data class SchoolInfo(
    val id: String,
    val name: String,
    val shortName: String = "",
    val city: String = "",
    val schoolTypes: String = "Hauptschule,Realschule,Gymnasium",
    val schulportalId: String = "",
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class SchoolPaths(
    val schoolId: String,
    val dbPath: String,
    val dataDir: String,
    val avatarsDir: String,
    val newsImagesDir: String
)

object SchoolManager {
    const val DEFAULT_SCHOOL_ID = "merianschule"

    @Volatile
    private var registryDataSource: HikariDataSource? = null

    private fun getBaseDir(): File {
        val dbFile = File(ServerConfig.dbPath)
        return dbFile.parentFile ?: File(ServerConfig.dataDir)
    }

    private fun getRegistryDbPath(): String {
        val baseDir = getBaseDir()
        if (!baseDir.exists()) baseDir.mkdirs()
        return File(baseDir, "schools.db").absolutePath
    }

    @Synchronized
    fun initRegistry() {
        val registryPath = getRegistryDbPath()
        val existing = registryDataSource
        if (existing != null && !existing.isClosed) {
            // Re-init if DB_PATH changed (e.g., in tests)
            if (existing.jdbcUrl == "jdbc:sqlite:$registryPath") {
                return
            }
            existing.close()
        }

        val config = HikariConfig().apply {
            jdbcUrl = "jdbc:sqlite:$registryPath"
            driverClassName = "org.sqlite.JDBC"
            maximumPoolSize = 4
            isAutoCommit = true
            transactionIsolation = "TRANSACTION_SERIALIZABLE"
            poolName = "SchoolsRegistryPool"
        }
        val ds = HikariDataSource(config)
        registryDataSource = ds

        ds.connection.use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA journal_mode = WAL;")
                stmt.execute("PRAGMA busy_timeout = 5000;")
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS schools (
                        id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        short_name TEXT NOT NULL DEFAULT '',
                        city TEXT NOT NULL DEFAULT '',
                        school_types TEXT NOT NULL DEFAULT 'Hauptschule,Realschule,Gymnasium',
                        schulportal_id TEXT NOT NULL DEFAULT '',
                        is_default INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    );
                    """.trimIndent()
                )
            }

            // Ensure default school exists
            val hasDefault = conn.prepareStatement("SELECT 1 FROM schools WHERE id = ?").use { ps ->
                ps.setString(1, DEFAULT_SCHOOL_ID)
                ps.executeQuery().use { it.next() }
            }
            if (!hasDefault) {
                val now = System.currentTimeMillis()
                conn.prepareStatement(
                    """
                    INSERT INTO schools (id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?)
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, DEFAULT_SCHOOL_ID)
                    ps.setString(2, "Merianschule Seligenstadt")
                    ps.setString(3, "Merianschule")
                    ps.setString(4, "Seligenstadt")
                    ps.setString(5, "Hauptschule,Realschule,Gymnasium")
                    ps.setString(6, System.getenv("SCHULPORTAL_SCHOOL_ID") ?: "4322")
                    ps.setLong(7, now)
                    ps.setLong(8, now)
                    ps.executeUpdate()
                }
            }
        }
    }

    private suspend fun <T> queryRegistry(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        initRegistry()
        val ds = registryDataSource ?: error("Schools registry not initialized")
        ds.connection.use(block)
    }

    fun getPaths(schoolId: String): SchoolPaths {
        val cleanId = sanitizeId(schoolId).ifBlank { DEFAULT_SCHOOL_ID }
        return if (cleanId == DEFAULT_SCHOOL_ID) {
            SchoolPaths(
                schoolId = DEFAULT_SCHOOL_ID,
                dbPath = ServerConfig.dbPath,
                dataDir = ServerConfig.dataDir,
                avatarsDir = ServerConfig.avatarsDir,
                newsImagesDir = ServerConfig.newsImagesDir
            )
        } else {
            val schoolDir = File(getBaseDir(), "schools/$cleanId")
            SchoolPaths(
                schoolId = cleanId,
                dbPath = File(schoolDir, "school.db").absolutePath,
                dataDir = schoolDir.absolutePath,
                avatarsDir = File(schoolDir, "avatars").absolutePath,
                newsImagesDir = File(schoolDir, "news_images").absolutePath
            )
        }
    }

    fun ensureSchoolDirectories(schoolId: String) {
        val paths = getPaths(schoolId)
        File(paths.dbPath).parentFile?.let { if (!it.exists()) it.mkdirs() }
        File(paths.dataDir).let { if (!it.exists()) it.mkdirs() }
        File(paths.avatarsDir).let { if (!it.exists()) it.mkdirs() }
        File(paths.newsImagesDir).let { if (!it.exists()) it.mkdirs() }
    }

    fun sanitizeId(raw: String): String {
        return raw.trim().lowercase()
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(Regex("[^a-z0-9_-]"), "-")
            .replace(Regex("-+"), "-")
            .trim('-')
            .take(48)
    }

    private fun generateSlugFromName(name: String): String {
        val base = sanitizeId(name)
        return base.ifBlank { "school-" + UUID.randomUUID().toString().take(8) }
    }

    suspend fun listSchools(): List<SchoolInfo> = queryRegistry { conn ->
        val list = mutableListOf<SchoolInfo>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery(
                "SELECT id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at FROM schools ORDER BY is_default DESC, name COLLATE NOCASE ASC;"
            ).use { rs ->
                while (rs.next()) {
                    list.add(
                        SchoolInfo(
                            id = rs.getString("id"),
                            name = rs.getString("name"),
                            shortName = rs.getString("short_name") ?: "",
                            city = rs.getString("city") ?: "",
                            schoolTypes = rs.getString("school_types") ?: "",
                            schulportalId = rs.getString("schulportal_id") ?: "",
                            isDefault = rs.getInt("is_default") == 1,
                            createdAt = rs.getLong("created_at"),
                            updatedAt = rs.getLong("updated_at")
                        )
                    )
                }
            }
        }
        list
    }

    suspend fun getSchool(id: String): SchoolInfo? = queryRegistry { conn ->
        conn.prepareStatement(
            "SELECT id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at FROM schools WHERE id = ?;"
        ).use { ps ->
            ps.setString(1, id.trim())
            ps.executeQuery().use { rs ->
                if (rs.next()) {
                    SchoolInfo(
                        id = rs.getString("id"),
                        name = rs.getString("name"),
                        shortName = rs.getString("short_name") ?: "",
                        city = rs.getString("city") ?: "",
                        schoolTypes = rs.getString("school_types") ?: "",
                        schulportalId = rs.getString("schulportal_id") ?: "",
                        isDefault = rs.getInt("is_default") == 1,
                        createdAt = rs.getLong("created_at"),
                        updatedAt = rs.getLong("updated_at")
                    )
                } else null
            }
        }
    }

    suspend fun exists(id: String): Boolean = getSchool(id) != null

    suspend fun createSchool(
        requestedId: String? = null,
        name: String,
        shortName: String = "",
        city: String = "",
        schoolTypes: String = "Hauptschule,Realschule,Gymnasium",
        schulportalId: String = ""
    ): SchoolInfo {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Schulname darf nicht leer sein." }

        val candidateId = if (!requestedId.isNullOrBlank()) {
            sanitizeId(requestedId)
        } else {
            generateSlugFromName(cleanName)
        }
        require(candidateId.isNotBlank()) { "Ungültige Schul-ID." }

        val now = System.currentTimeMillis()
        val finalId = queryRegistry { conn ->
            var uniqueId = candidateId
            if (!requestedId.isNullOrBlank()) {
                val exists = conn.prepareStatement("SELECT 1 FROM schools WHERE id = ?").use { ps ->
                    ps.setString(1, uniqueId)
                    ps.executeQuery().use { it.next() }
                }
                if (exists) throw IllegalArgumentException("Eine Schule mit der ID '$uniqueId' existiert bereits.")
            } else {
                var suffix = 2
                while (conn.prepareStatement("SELECT 1 FROM schools WHERE id = ?").use { ps ->
                        ps.setString(1, uniqueId)
                        ps.executeQuery().use { it.next() }
                    }) {
                    uniqueId = "${candidateId.take(42)}-$suffix"
                    suffix++
                }
            }

            conn.prepareStatement(
                """
                INSERT INTO schools (id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 0, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, uniqueId)
                ps.setString(2, cleanName)
                ps.setString(3, shortName.trim().ifBlank { cleanName })
                ps.setString(4, city.trim())
                ps.setString(5, schoolTypes.trim())
                ps.setString(6, schulportalId.trim())
                ps.setLong(7, now)
                ps.setLong(8, now)
                ps.executeUpdate()
            }
            uniqueId
        }

        // Initialize isolated database & directories for the new school
        DatabaseFactory.initSchool(finalId, seedNews = false)

        return SchoolInfo(
            id = finalId,
            name = cleanName,
            shortName = shortName.trim().ifBlank { cleanName },
            city = city.trim(),
            schoolTypes = schoolTypes.trim(),
            schulportalId = schulportalId.trim(),
            isDefault = false,
            createdAt = now,
            updatedAt = now
        )
    }

    suspend fun updateSchool(
        id: String,
        name: String,
        shortName: String,
        city: String,
        schoolTypes: String,
        schulportalId: String
    ): SchoolInfo? {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Schulname darf nicht leer sein." }
        val now = System.currentTimeMillis()
        val updated = queryRegistry { conn ->
            conn.prepareStatement(
                """
                UPDATE schools
                SET name = ?, short_name = ?, city = ?, school_types = ?, schulportal_id = ?, updated_at = ?
                WHERE id = ?
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, cleanName)
                ps.setString(2, shortName.trim().ifBlank { cleanName })
                ps.setString(3, city.trim())
                ps.setString(4, schoolTypes.trim())
                ps.setString(5, schulportalId.trim())
                ps.setLong(6, now)
                ps.setString(7, id.trim())
                ps.executeUpdate() > 0
            }
        }
        return if (updated) getSchool(id) else null
    }

    suspend fun deleteSchool(id: String): Boolean {
        val cleanId = id.trim()
        if (cleanId == DEFAULT_SCHOOL_ID) {
            throw IllegalArgumentException("Die Standard-Schule kann nicht gelöscht werden.")
        }
        val existing = getSchool(cleanId) ?: return false
        if (existing.isDefault) {
            throw IllegalArgumentException("Die Standard-Schule kann nicht gelöscht werden.")
        }

        DatabaseFactory.closeSchool(cleanId)

        val deleted = queryRegistry { conn ->
            conn.prepareStatement("DELETE FROM schools WHERE id = ?").use { ps ->
                ps.setString(1, cleanId)
                ps.executeUpdate() > 0
            }
        }

        if (deleted) {
            val paths = getPaths(cleanId)
            val schoolDir = File(paths.dataDir)
            if (schoolDir.exists() && schoolDir.name == cleanId) {
                schoolDir.deleteRecursively()
            }
        }
        return deleted
    }
}
