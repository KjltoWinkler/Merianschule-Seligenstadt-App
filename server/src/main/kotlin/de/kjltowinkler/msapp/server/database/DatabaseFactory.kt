package de.kjltowinkler.msapp.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.kjltowinkler.msapp.server.config.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import java.net.URI
import java.sql.Connection

object DatabaseFactory {
    @Volatile
    private var dataSource: HikariDataSource? = null

    data class JdbcCredentials(
        val jdbcUrl: String,
        val user: String,
        val password: String
    )

    /**
     * Wandelt Managed-Hosting-URIs (postgres:// / postgresql://) automatisch in JDBC-URLs um
     * und extrahiert optional eingebettete Credentials sowie SSL-Parameter.
     */
    internal fun parseJdbcCredentials(
        rawUrl: String,
        fallbackUser: String,
        fallbackPassword: String,
        defaultSslMode: String = ServerConfig.dbSslMode
    ): JdbcCredentials {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("jdbc:postgresql://")) {
            val withSsl = if (!trimmed.contains("sslmode=") && defaultSslMode.isNotBlank()) {
                val sep = if (trimmed.contains("?")) "&" else "?"
                "$trimmed${sep}sslmode=$defaultSslMode"
            } else trimmed
            return JdbcCredentials(withSsl, fallbackUser, fallbackPassword)
        }

        if (trimmed.startsWith("postgres://") || trimmed.startsWith("postgresql://")) {
            val uri = URI(trimmed)
            val host = uri.host ?: error("Ungültiger Datenbank-Host in DATABASE_URL")
            val port = if (uri.port > 0) uri.port else 5432
            val path = uri.rawPath.orEmpty().ifBlank { "/postgres" }
            val query = uri.rawQuery
            val userInfo = uri.userInfo?.split(":", limit = 2)
            val user = userInfo?.getOrNull(0)?.takeIf { it.isNotBlank() } ?: fallbackUser
            val password = userInfo?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: fallbackPassword
            val queryPart = buildString {
                if (!query.isNullOrBlank()) append(query)
                if (!query.orEmpty().contains("sslmode=") && defaultSslMode.isNotBlank()) {
                    if (isNotEmpty()) append("&")
                    append("sslmode=").append(defaultSslMode)
                }
            }
            val jdbc = if (queryPart.isNotEmpty()) {
                "jdbc:postgresql://$host:$port$path?$queryPart"
            } else {
                "jdbc:postgresql://$host:$port$path"
            }
            return JdbcCredentials(jdbc, user, password)
        }

        return JdbcCredentials(trimmed, fallbackUser, fallbackPassword)
    }

    @Synchronized
    fun init() {
        ServerConfig.ensureDataDirectory()
        ServerConfig.ensureAvatarsDirectory()
        ServerConfig.ensureNewsImagesDirectory()

        val existing = dataSource
        if (existing != null && !existing.isClosed) {
            return
        }

        if (ServerConfig.dbRunMigrationsOnStartup) {
            runMigrations()
        }

        val creds = parseJdbcCredentials(
            rawUrl = ServerConfig.databaseUrl,
            fallbackUser = ServerConfig.dbUser,
            fallbackPassword = ServerConfig.dbPassword
        )

        val config = HikariConfig().apply {
            jdbcUrl = creds.jdbcUrl
            username = creds.user
            password = creds.password
            driverClassName = "org.postgresql.Driver"
            maximumPoolSize = ServerConfig.dbPoolSize
            minimumIdle = (ServerConfig.dbPoolSize / 3).coerceIn(1, 5)
            isAutoCommit = true
            connectionTimeout = 10_000L
            idleTimeout = 300_000L
            maxLifetime = 1_500_000L
            poolName = "NotesPlusPostgresPool"
            addDataSourceProperty("prepareThreshold", "5")
            addDataSourceProperty("reWriteBatchedInserts", "true")
            addDataSourceProperty("tcpKeepAlive", "true")
            addDataSourceProperty("ApplicationName", "NotesPlusBackend")
        }

        dataSource = HikariDataSource(config)

        SchoolManager.initRegistry()

        // Initiale Beispiel-News für die Standard-Schule anlegen, falls noch leer
        kotlinx.coroutines.runBlocking {
            withSchool(SchoolManager.DEFAULT_SCHOOL_ID) {
                de.kjltowinkler.msapp.server.repository.NewsServerRepository.seedInitialNewsIfEmpty()
            }
        }
    }

    fun runMigrations() {
        val creds = parseJdbcCredentials(
            rawUrl = ServerConfig.dbMigrationUrl,
            fallbackUser = ServerConfig.dbMigrationUser,
            fallbackPassword = ServerConfig.dbMigrationPassword
        )
        Flyway.configure()
            .dataSource(creds.jdbcUrl, creds.user, creds.password)
            .locations("classpath:db/migration")
            .baselineOnMigrate(true)
            .load()
            .migrate()
    }

    /**
     * Platzhalter-Kompatibilität für Schul-Anlage/Reset (in PostgreSQL teilt sich alles den zentralen Pool).
     */
    fun initSchool(schoolId: String, seedNews: Boolean = false) {
        if (seedNews) {
            kotlinx.coroutines.runBlocking {
                withSchool(schoolId) {
                    de.kjltowinkler.msapp.server.repository.NewsServerRepository.seedInitialNewsIfEmpty()
                }
            }
        }
    }

    fun closeSchool(schoolId: String) {
        de.kjltowinkler.msapp.server.repository.SchoolTaskRepository.invalidateCache(schoolId)
        de.kjltowinkler.msapp.server.repository.ExamServerRepository.invalidateCache(schoolId)
    }

    @Synchronized
    fun close() {
        dataSource?.let { ds ->
            if (!ds.isClosed) ds.close()
        }
        dataSource = null
    }

    private fun requireDataSource(): HikariDataSource {
        val ds = dataSource
        if (ds != null && !ds.isClosed) return ds
        init()
        return dataSource ?: error("PostgreSQL DataSource konnte nicht initialisiert werden.")
    }

    private suspend fun <T> withTenantConnection(
        schoolId: String?,
        readOnly: Boolean,
        block: (Connection) -> T
    ): T {
        val targetSchoolId = (schoolId ?: currentSchoolId()).trim()
        require(targetSchoolId.isNotBlank()) { "Mandanten-Kontext (schoolId) darf nicht leer sein." }

        return withContext(Dispatchers.IO) {
            val ds = requireDataSource()
            ds.connection.use { conn ->
                val prevAutoCommit = conn.autoCommit
                val prevReadOnly = conn.isReadOnly
                conn.autoCommit = false
                conn.isReadOnly = readOnly
                try {
                    // Transaktionslokaler Mandanten-Kontext (is_local = true): kein Pool-Leak möglich!
                    conn.prepareStatement("SELECT set_config('app.school_id', ?, true);").use { ps ->
                        ps.setString(1, targetSchoolId)
                        ps.execute()
                    }
                    val result = block(conn)
                    conn.commit()
                    result
                } catch (e: Throwable) {
                    runCatching { conn.rollback() }
                    throw e
                } finally {
                    runCatching {
                        conn.isReadOnly = prevReadOnly
                        conn.autoCommit = prevAutoCommit
                    }
                }
            }
        }
    }

    /**
     * Führt reine Leseabfragen im transaktionslokalen RLS-Kontext (readOnly = true) aus.
     */
    suspend fun <T> read(schoolId: String? = null, block: (Connection) -> T): T =
        withTenantConnection(schoolId, readOnly = true, block = block)

    /**
     * Führt Schreibzugriffe in einer atomaren Transaktion mit RLS-Kontext (readOnly = false) aus.
     */
    suspend fun <T> write(schoolId: String? = null, block: (Connection) -> T): T =
        withTenantConnection(schoolId, readOnly = false, block = block)

    /**
     * Kompatibilitätsmethode für gemischte Lese-/Schreibblöcke mit aktivem RLS-Kontext.
     */
    suspend fun <T> query(schoolId: String? = null, block: (Connection) -> T): T =
        withTenantConnection(schoolId, readOnly = false, block = block)

    /**
     * Führt einen Hintergrund-Job (z. B. Schulportal-Auto-Sync) clusterweit exklusiv auf genau einer Node aus.
     * Acquire und Unlock laufen garantiert auf derselben physischen PostgreSQL-Connection.
     */
    suspend fun withAdvisoryLock(lockKey: String, block: suspend () -> Unit): Boolean {
        val ds = requireDataSource()
        val conn = withContext(Dispatchers.IO) { ds.connection }
        return conn.use { c ->
            val acquired = withContext(Dispatchers.IO) {
                runCatching {
                    c.prepareStatement("SELECT pg_try_advisory_lock(hashtext(?));").use { ps ->
                        ps.setString(1, lockKey)
                        ps.executeQuery().use { rs -> if (rs.next()) rs.getBoolean(1) else false }
                    }
                }.getOrDefault(false)
            }
            if (!acquired) return@use false
            try {
                block()
                true
            } finally {
                withContext(Dispatchers.IO) {
                    runCatching {
                        c.prepareStatement("SELECT pg_advisory_unlock(hashtext(?));").use { ps ->
                            ps.setString(1, lockKey)
                            ps.execute()
                        }
                    }
                }
            }
        }
    }

    /**
     * Registry-Zugriff auf die Tabelle `schools` (Schreibzugriffe setzen explizit app.is_registry_admin = 'true').
     */
    suspend fun <T> registry(isAdminWrite: Boolean = false, block: (Connection) -> T): T =
        withContext(Dispatchers.IO) {
            val ds = requireDataSource()
            ds.connection.use { conn ->
                val prevAutoCommit = conn.autoCommit
                val prevReadOnly = conn.isReadOnly
                conn.autoCommit = false
                conn.isReadOnly = !isAdminWrite
                try {
                    if (isAdminWrite) {
                        conn.prepareStatement("SELECT set_config('app.is_registry_admin', 'true', true);").use { ps ->
                            ps.execute()
                        }
                    }
                    val result = block(conn)
                    conn.commit()
                    result
                } catch (e: Throwable) {
                    runCatching { conn.rollback() }
                    throw e
                } finally {
                    runCatching {
                        conn.isReadOnly = prevReadOnly
                        conn.autoCommit = prevAutoCommit
                    }
                }
            }
        }
}
