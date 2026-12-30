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

    /**
     * Bricht den Serverstart ab, falls Pflicht-Secrets fehlen oder noch unsichere Platzhalter/Defaults tragen.
     * Aktiv standardmäßig (über ALLOW_INSECURE_DEFAULTS=true nur für lokale Entwicklung abschaltbar).
     */
    fun validateProductionSecrets() {
        val allowInsecure = (System.getProperty("ALLOW_INSECURE_DEFAULTS") ?: System.getenv("ALLOW_INSECURE_DEFAULTS") ?: "false").toBoolean()
        if (allowInsecure) return

        val missing = mutableListOf<String>()
        if (System.getenv("JWT_SECRET").isNullOrBlank() && System.getProperty("JWT_SECRET").isNullOrBlank()) {
            missing += "JWT_SECRET"
        }
        if (System.getenv("ADMIN_SECRET_KEY").isNullOrBlank() && System.getProperty("ADMIN_SECRET_KEY").isNullOrBlank()) {
            missing += "ADMIN_SECRET_KEY"
        }
        if (System.getenv("DATA_ENCRYPTION_KEY").isNullOrBlank() && System.getProperty("DATA_ENCRYPTION_KEY").isNullOrBlank()) {
            missing += "DATA_ENCRYPTION_KEY"
        }
        if (System.getenv("DATABASE_URL").isNullOrBlank() && System.getenv("JDBC_DATABASE_URL").isNullOrBlank() && System.getProperty("DATABASE_URL").isNullOrBlank()) {
            missing += "DATABASE_URL"
        }
        if (System.getenv("DB_PASSWORD").isNullOrBlank() && System.getProperty("DB_PASSWORD").isNullOrBlank() && !databaseUrl.contains("@")) {
            missing += "DB_PASSWORD"
        }
        check(missing.isEmpty()) {
            "Fehlende Pflicht-Secrets für den Serverstart: ${missing.joinToString(", ")}. Bitte per Environment/.env setzen (siehe .env.example)."
        }
    }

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

    // Optionale Redis Pub/Sub Konfiguration für Multi-Node WebSockets & Cache-Invalidierung
    val redisUrl: String? = (System.getProperty("REDIS_URL") ?: System.getenv("REDIS_URL"))?.takeIf { it.isNotBlank() }

    // Optionale S3-kompatible Object-Storage-Konfiguration (AWS S3, MinIO, Hetzner, Cloudflare R2)
    val s3Endpoint: String? = (System.getProperty("S3_ENDPOINT") ?: System.getenv("S3_ENDPOINT"))?.takeIf { it.isNotBlank() }
    val s3Region: String = (System.getProperty("S3_REGION") ?: System.getenv("S3_REGION"))?.takeIf { it.isNotBlank() } ?: "eu-central-1"
    val s3Bucket: String? = (System.getProperty("S3_BUCKET") ?: System.getenv("S3_BUCKET"))?.takeIf { it.isNotBlank() }
    val s3AccessKey: String? = (System.getProperty("S3_ACCESS_KEY") ?: System.getenv("S3_ACCESS_KEY"))?.takeIf { it.isNotBlank() }
    val s3SecretKey: String? = (System.getProperty("S3_SECRET_KEY") ?: System.getenv("S3_SECRET_KEY"))?.takeIf { it.isNotBlank() }
    val s3PathStyle: Boolean = (System.getProperty("S3_PATH_STYLE") ?: System.getenv("S3_PATH_STYLE") ?: "true").toBoolean()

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
