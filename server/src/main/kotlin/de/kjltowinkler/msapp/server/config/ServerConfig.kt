package de.kjltowinkler.msapp.server.config

import java.io.File

object ServerConfig {
    val port: Int = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val host: String = System.getenv("HOST") ?: "0.0.0.0"

    val jwtSecret: String = System.getenv("JWT_SECRET") ?: "merianschule-seligenstadt-secret-key-2026-safe-production"
    val jwtIssuer: String = System.getenv("JWT_ISSUER") ?: "https://merianschule-app.de"
    val jwtAudience: String = System.getenv("JWT_AUDIENCE") ?: "merianschule-app-users"
    val jwtRealm: String = "Merianschule App Access"

    val adminKey: String = System.getProperty("ADMIN_SECRET_KEY") ?: System.getenv("ADMIN_SECRET_KEY") ?: "merian-admin-secret-2026"
    val dataEncryptionKey: String = System.getProperty("DATA_ENCRYPTION_KEY") ?: System.getenv("DATA_ENCRYPTION_KEY") ?: (jwtSecret + "-data-encryption-salt-2026")
    val geminiApiKey: String? = System.getProperty("GEMINI_API_KEY") ?: System.getenv("GEMINI_API_KEY")
    val rmvApiKey: String? = System.getProperty("RMV_API_KEY") ?: System.getenv("RMV_API_KEY") ?: "afaf1ef1-1fc8-4654-b90a-45d583ee7985"

    val dataDir: String = System.getProperty("DATA_DIR") ?: System.getenv("DATA_DIR") ?: "data"
    val dbPath: String = System.getProperty("DB_PATH") ?: System.getenv("DB_PATH") ?: "$dataDir/merianschule.db"

    // Managed PostgreSQL Konfiguration (unterstützt JDBC-URL und postgres://-URI)
    val databaseUrl: String = System.getProperty("DATABASE_URL")
        ?: System.getenv("DATABASE_URL")
        ?: System.getenv("JDBC_DATABASE_URL")
        ?: "jdbc:postgresql://localhost:5432/msapp?sslmode=require"
    val dbUser: String = System.getProperty("DB_USER") ?: System.getenv("DB_USER") ?: "msapp_app"
    val dbPassword: String = System.getProperty("DB_PASSWORD") ?: System.getenv("DB_PASSWORD") ?: ""
    val dbSslMode: String = System.getProperty("DB_SSL_MODE") ?: System.getenv("DB_SSL_MODE") ?: "require"
    val dbPoolSize: Int = (System.getProperty("DB_POOL_SIZE") ?: System.getenv("DB_POOL_SIZE"))?.toIntOrNull()?.coerceIn(2, 100) ?: 15

    // Optionale getrennte Migrations-Rolle für Flyway (damit msapp_app ohne SUPERUSER/BYPASSRLS läuft)
    val dbMigrationUrl: String = System.getProperty("DB_MIGRATION_URL") ?: System.getenv("DB_MIGRATION_URL") ?: databaseUrl
    val dbMigrationUser: String = System.getProperty("DB_MIGRATION_USER") ?: System.getenv("DB_MIGRATION_USER") ?: dbUser
    val dbMigrationPassword: String = System.getProperty("DB_MIGRATION_PASSWORD") ?: System.getenv("DB_MIGRATION_PASSWORD") ?: dbPassword
    val dbRunMigrationsOnStartup: Boolean = (System.getProperty("DB_AUTO_MIGRATE") ?: System.getenv("DB_AUTO_MIGRATE") ?: "true").toBoolean()

    val avatarsDir: String get() = "$dataDir/avatars"
    val newsImagesDir: String get() = "$dataDir/news_images"

    fun ensureDataDirectory() {
        val dir = File(dataDir)
        if (!dir.exists()) {
            dir.mkdirs()
        }
    }

    fun ensureAvatarsDirectory() {
        ensureDataDirectory()
        val dir = File(avatarsDir)
        if (!dir.exists()) {
            dir.mkdirs()
        }
    }

    fun ensureNewsImagesDirectory() {
        ensureDataDirectory()
        val dir = File(newsImagesDir)
        if (!dir.exists()) {
            dir.mkdirs()
        }
    }
}
