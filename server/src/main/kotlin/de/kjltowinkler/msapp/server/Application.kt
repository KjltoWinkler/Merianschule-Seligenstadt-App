package de.kjltowinkler.msapp.server

import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.auth.SimpleApiResponse
import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.withSchool
import de.kjltowinkler.msapp.server.repository.SubstitutionServerRepository
import de.kjltowinkler.msapp.server.repository.TimetableServerRepository
import de.kjltowinkler.msapp.server.repository.UserRepository
import de.kjltowinkler.msapp.server.routes.*
import de.kjltowinkler.msapp.server.security.JwtService
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.compression.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.slf4j.event.Level

fun main() {
    println("==================================================")
    println("  Notes+ - Backend Server  ")
    println("==================================================")
    println("Port: ${ServerConfig.port}")
    println("Data Directory: ${ServerConfig.dataDir}")
    println("DB Engine: PostgreSQL (SSL=${ServerConfig.dbSslMode}, Pool=${ServerConfig.dbPoolSize})")
    println("Redis Pub/Sub: ${if (!ServerConfig.redisUrl.isNullOrBlank()) "enabled" else "disabled (single-node)"}")
    println("Object Storage (S3): ${if (!ServerConfig.s3Bucket.isNullOrBlank()) ServerConfig.s3Bucket else "disabled (local disk)"}")
    println("Admin Key set: ${ServerConfig.adminKey.isNotBlank()}")
    println("==================================================")

    ServerConfig.validateProductionSecrets()
    DatabaseFactory.init()

    runBlocking {
        // Initialize default data if tables are empty
        SubstitutionServerRepository.initDefaultsIfEmpty()
        TimetableServerRepository.initDefaultsIfEmpty()
        de.kjltowinkler.msapp.server.service.SchulportalSyncService.init()

        // Ensure default admin user exists
        val existingAdmin = UserRepository.findByUsernameOrEmail("admin")
        if (existingAdmin == null) {
            val adminPassword = System.getenv("ADMIN_DEFAULT_PASSWORD")?.takeIf { it.isNotBlank() }
                ?: error("ADMIN_DEFAULT_PASSWORD muss gesetzt sein, um den initialen Admin-Account anzulegen.")
            try {
                UserRepository.createUser(
                    RegisterRequest(
                        username = "admin",
                        email = "admin@merianschule-seligenstadt.de",
                        password = adminPassword,
                        fullName = "Administrator",
                        className = "Schulleitung",
                        schoolType = "Verwaltung",
                        classTeacher = "Schulleitung"
                    ),
                    role = "ADMIN"
                )
                println("Standard-Admin-Benutzer initialisiert: admin (Passwort: $adminPassword)")
            } catch (e: Exception) {
                println("Admin-User existiert bereits oder Initialisierungsfehler: ${e.message}")
            }
        }
    }

    embeddedServer(Netty, port = ServerConfig.port, host = ServerConfig.host, module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    de.kjltowinkler.msapp.server.service.RedisEventBus.start()
    monitor.subscribe(ApplicationStopped) {
        de.kjltowinkler.msapp.server.service.RedisEventBus.close()
        de.kjltowinkler.msapp.server.service.MediaStorageService.close()
        DatabaseFactory.close()
    }
    de.kjltowinkler.msapp.server.service.SchulportalSyncService.startBackgroundScheduler(this)

    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 15.seconds
        maxFrameSize = 64 * 1024L // 64 KB Limit gegen DoS/OOM durch übergroße Frames
        masking = false
    }

    install(Compression) {
        gzip {
            priority = 1.0
            minimumSize(1024)
            matchContentType(
                ContentType.Application.Json,
                ContentType.Text.Plain,
                ContentType.Text.Html,
                ContentType.Text.CSS,
                ContentType.Text.JavaScript,
                ContentType.Application.JavaScript,
                ContentType.Image.SVG
            )
        }
        deflate {
            priority = 0.5
            minimumSize(1024)
            matchContentType(
                ContentType.Application.Json,
                ContentType.Text.Plain,
                ContentType.Text.Html
            )
        }
    }

    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            isLenient = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        })
    }

    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.CacheControl)
        allowHeader(HttpHeaders.Pragma)
        allowHeader("X-Admin-Key")
        allowHeader("X-School-Id")
        allowHeader("X-Client-Instance")
        allowHeader("X-Client-Instance-Id")
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Get)
    }

    install(CallLogging) {
        level = Level.INFO
    }

    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled Exception: ", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                SimpleApiResponse(false, "Interner Serverfehler: ${cause.localizedMessage ?: "Unbekannter Fehler"}")
            )
        }
    }

    install(Authentication) {
        jwt("auth-jwt") {
            realm = ServerConfig.jwtRealm
            verifier(JwtService.verifier)
            validate { credential ->
                JwtService.validateCredential(credential)
            }
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Token ist ungültig oder abgelaufen."))
            }
        }
    }

    intercept(ApplicationCallPipeline.Call) {
        val path = call.request.path()
        val requestedSchool = call.explicitRequestedSchoolId()
        val isGlobalSuperAdmin = hasValidGlobalAdminKey(call)

        val schoolId = if (isGlobalSuperAdmin) {
            // Nur der globale Super-Admin-Key darf frei zwischen Mandanten wechseln
            requestedSchool ?: SchoolManager.DEFAULT_SCHOOL_ID
        } else {
            val authHeader = call.request.header("Authorization")
            val tokenSchool = if (authHeader != null && authHeader.startsWith("Bearer ")) {
                JwtService.verifyTokenWithSchool(authHeader.removePrefix("Bearer ").trim())?.second
            } else null

            if (tokenSchool != null) {
                // Strikte Mandantenbindung für User- UND Schul-Admin-JWTs:
                // Abweichende X-School-Id / ?schoolId= Parameter werden hart mit 403 blockiert.
                if (requestedSchool != null && requestedSchool != tokenSchool) {
                    call.respond(
                        HttpStatusCode.Forbidden,
                        SimpleApiResponse(false, "Mandantenwechsel nicht erlaubt: Token ist an Schule '$tokenSchool' gebunden.")
                    )
                    return@intercept
                }
                tokenSchool
            } else {
                requestedSchool ?: SchoolManager.DEFAULT_SCHOOL_ID
            }
        }

        if (schoolId != SchoolManager.DEFAULT_SCHOOL_ID && !SchoolManager.exists(schoolId)) {
            call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Schule '$schoolId' nicht gefunden."))
            return@intercept
        }

        withSchool(schoolId) {
            proceed()
        }
    }

@kotlinx.serialization.Serializable
data class RootInfoResponse(
    val service: String,
    val status: String,
    val version: String,
    val docs: String
)

@kotlinx.serialization.Serializable
data class HealthStatusResponse(
    val status: String,
    val timestamp: Long
)

    routing {
        get("/") {
            call.respond(RootInfoResponse(
                service = "Notes+ Backend",
                status = "UP",
                version = "1.0.0",
                docs = "/api/admin/stats"
            ))
        }

        get("/health") {
            call.respond(HealthStatusResponse(status = "OK", timestamp = System.currentTimeMillis()))
        }

        authRoutes()
        userRoutes()
        taskRoutes()
        examRoutes()
        substitutionRoutes()
        timetableRoutes()
        newsRoutes()
        adminRoutes()
        schoolRoutes()
        adminWebPanel()
        appUpdateRoutes()
        transitRoutes()
    }
}
