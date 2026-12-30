package de.kjltowinkler.msapp.server.database

import de.kjltowinkler.msapp.server.config.ServerConfig
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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

    private const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 Minuten TTL zusätzlich zur Event-Invalidierung
    private val schoolCache = ConcurrentHashMap<String, SchoolInfo>()

    @Volatile
    private var cacheLoadedAt: Long = 0L

    internal fun invalidateCacheLocal() {
        schoolCache.clear()
        cacheLoadedAt = 0L
    }

    private fun invalidateCache(broadcast: Boolean = false) {
        invalidateCacheLocal()
        if (broadcast) {
            de.kjltowinkler.msapp.server.service.RedisEventBus.publishCacheInvalidation("schools")
        }
    }

    private fun getBaseDir(): File = File(ServerConfig.dataDir)

    fun initRegistry() {
        // Schema & Default-Schule werden über Flyway (V1__initial_postgres_rls.sql) bereitgestellt.
        invalidateCache()
    }

    private suspend fun ensureCacheLoaded() {
        val now = System.currentTimeMillis()
        if (cacheLoadedAt > 0L && now - cacheLoadedAt < CACHE_TTL_MS) return
        val loaded = DatabaseFactory.registry(isAdminWrite = false) { conn ->
            val map = mutableMapOf<String, SchoolInfo>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery(
                    "SELECT id, name, short_name, city, school_types, schulportal_id, is_default, created_at, updated_at FROM schools;"
                ).use { rs ->
                    while (rs.next()) {
                        val info = SchoolInfo(
                            id = rs.getString("id"),
                            name = rs.getString("name"),
                            shortName = rs.getString("short_name") ?: "",
                            city = rs.getString("city") ?: "",
                            schoolTypes = rs.getString("school_types") ?: "",
                            schulportalId = rs.getString("schulportal_id") ?: "",
                            isDefault = rs.getBoolean("is_default"),
                            createdAt = rs.getLong("created_at"),
                            updatedAt = rs.getLong("updated_at")
                        )
                        map[info.id] = info
                    }
                }
            }
            map
        }
        schoolCache.clear()
        schoolCache.putAll(loaded)
        cacheLoadedAt = now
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

    suspend fun listSchools(): List<SchoolInfo> {
        ensureCacheLoaded()
        return schoolCache.values.sortedWith(
            compareByDescending<SchoolInfo> { it.isDefault }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        )
    }

    suspend fun getSchool(id: String): SchoolInfo? {
        ensureCacheLoaded()
        return schoolCache[id.trim()]
    }

    suspend fun exists(id: String): Boolean {
        ensureCacheLoaded()
        return schoolCache.containsKey(id.trim())
    }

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
        val finalId = DatabaseFactory.registry(isAdminWrite = true) { conn ->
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
                VALUES (?, ?, ?, ?, ?, ?, FALSE, ?, ?)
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

        ensureSchoolDirectories(finalId)

        val info = SchoolInfo(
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
        schoolCache[finalId] = info
        de.kjltowinkler.msapp.server.service.RedisEventBus.publishCacheInvalidation("schools")
        return info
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
        val cleanId = id.trim()
        require(cleanName.isNotBlank()) { "Schulname darf nicht leer sein." }
        val now = System.currentTimeMillis()
        val updated = DatabaseFactory.registry(isAdminWrite = true) { conn ->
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
                ps.setString(7, cleanId)
                ps.executeUpdate() > 0
            }
        }
        if (!updated) return null
        val existing = schoolCache[cleanId]
        val info = if (existing != null) {
            existing.copy(
                name = cleanName,
                shortName = shortName.trim().ifBlank { cleanName },
                city = city.trim(),
                schoolTypes = schoolTypes.trim(),
                schulportalId = schulportalId.trim(),
                updatedAt = now
            )
        } else {
            cacheLoadedAt = 0L
            return getSchool(cleanId)
        }
        schoolCache[cleanId] = info
        de.kjltowinkler.msapp.server.service.RedisEventBus.publishCacheInvalidation("schools")
        return info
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

        val deleted = DatabaseFactory.registry(isAdminWrite = true) { conn ->
            conn.prepareStatement("DELETE FROM schools WHERE id = ?").use { ps ->
                ps.setString(1, cleanId)
                ps.executeUpdate() > 0
            }
        }

        if (deleted) {
            schoolCache.remove(cleanId)
            de.kjltowinkler.msapp.server.service.RedisEventBus.publishCacheInvalidation("schools")
            val paths = getPaths(cleanId)
            val schoolDir = File(paths.dataDir)
            if (schoolDir.exists() && schoolDir.name == cleanId) {
                schoolDir.deleteRecursively()
            }
        }
        return deleted
    }
}
