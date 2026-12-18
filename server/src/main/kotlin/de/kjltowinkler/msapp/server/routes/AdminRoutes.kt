package de.kjltowinkler.msapp.server.routes

import com.auth0.jwt.JWT
import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.auth.SimpleApiResponse
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.sync.AdminStatusResponse
import de.kjltowinkler.msapp.data.sync.ClassTimetableDto
import de.kjltowinkler.msapp.data.task.SchoolTaskItem
import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.repository.SchoolTaskRepository
import de.kjltowinkler.msapp.server.repository.SubstitutionServerRepository
import de.kjltowinkler.msapp.server.repository.TaskRepository
import de.kjltowinkler.msapp.server.repository.TimetableServerRepository
import de.kjltowinkler.msapp.server.repository.UserRepository
import de.kjltowinkler.msapp.server.security.JwtService
import de.kjltowinkler.msapp.server.security.PasswordHasher
import de.kjltowinkler.msapp.server.websocket.TaskWebSocketManager
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveText
import io.ktor.utils.io.toByteArray
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AdminCreateUserRequest(
    val username: String,
    val email: String,
    val password: String = "",
    val fullName: String = "",
    val className: String = "9aR",
    val schoolType: String = "Realschule",
    val classTeacher: String = "Hr. Thomas",
    val studentId: String = "",
    val role: String = "USER",
    val courseIds: List<String> = emptyList()
)

@Serializable
data class AdminUpdateUserRequest(
    val username: String? = null,
    val email: String? = null,
    val fullName: String? = null,
    val className: String? = null,
    val schoolType: String? = null,
    val classTeacher: String? = null,
    val studentId: String? = null,
    val role: String? = null
)

@Serializable
data class AdminUserCoursesRequest(
    val courseIds: List<String> = emptyList()
)

@Serializable
data class AdminResetPasswordRequest(
    val newPassword: String = ""
)

@Serializable
data class ServerStatsResponse(
    val status: String,
    val totalUsers: Int,
    val totalTasks: Int,
    val totalSubstitutions: Int,
    val substitutionsLastUpdated: Long,
    val uptimeMillis: Long,
    val freeMemoryMb: Long,
    val totalMemoryMb: Long
)

private val serverStartTime = System.currentTimeMillis()

private val jsonParser = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private fun verifyAdminAccess(call: ApplicationCall): Boolean {
    // 1. Check Header X-Admin-Key
    val adminKeyHeader = call.request.header("X-Admin-Key")
    if (adminKeyHeader != null && adminKeyHeader == ServerConfig.adminKey) {
        return true
    }

    // 2. Check Bearer Token with role == "ADMIN"
    val authHeader = call.request.header("Authorization")
    if (authHeader != null && authHeader.startsWith("Bearer ")) {
        val token = authHeader.removePrefix("Bearer ").trim()
        return try {
            val decoded = JwtService.verifier.verify(token)
            val role = decoded.getClaim("role").asString()
            role.equals("ADMIN", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    return false
}

fun Route.adminRoutes() {
    route("/api/admin") {

        // User Management
        route("/users") {
            get {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                    return@get
                }
                val users = UserRepository.getAllUsers()
                call.respond(HttpStatusCode.OK, users)
            }

            post {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                    return@post
                }
                val req = runCatching { call.receive<AdminCreateUserRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Benutzerdaten."))
                    return@post
                }

                if (req.username.isBlank() || req.email.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Benutzername und E-Mail sind erforderlich."))
                    return@post
                }

                val finalPassword = if (req.password.isNotBlank()) {
                    if (req.password.trim().length < 6) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Das Passwort muss mindestens 6 Zeichen lang sein."))
                        return@post
                    }
                    req.password.trim()
                } else {
                    PasswordHasher.generateInitialPassword()
                }

                try {
                    val user = UserRepository.createUser(
                        RegisterRequest(
                            username = req.username,
                            email = req.email,
                            password = finalPassword,
                            fullName = req.fullName,
                            className = req.className,
                            schoolType = req.schoolType,
                            classTeacher = req.classTeacher,
                            avatarType = "initials",
                            avatarColorHex = 0xFF1B65A4L
                        ),
                        role = req.role.ifBlank { "USER" }.uppercase(),
                        hasCustomPassword = false,
                        studentId = req.studentId
                    )
                    if (req.courseIds.isNotEmpty()) {
                        de.kjltowinkler.msapp.server.repository.CourseServerRepository.assignCatalogCoursesToUser(
                            userId = user.id,
                            courseIds = req.courseIds
                        )
                    }
                    call.respond(HttpStatusCode.Created, user.toDto())
                } catch (e: IllegalArgumentException) {
                    call.respond(HttpStatusCode.Conflict, SimpleApiResponse(false, e.message ?: "Benutzer existiert bereits."))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Fehler beim Erstellen des Benutzers: ${e.message}"))
                }
            }

            put("/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@put
                }
                val id = call.parameters["id"]
                if (id.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt."))
                    return@put
                }
                val req = runCatching { call.receive<AdminUpdateUserRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Benutzerdaten."))
                    return@put
                }
                try {
                    val updated = UserRepository.adminUpdateUser(
                        userId = id,
                        username = req.username,
                        email = req.email,
                        fullName = req.fullName,
                        className = req.className,
                        schoolType = req.schoolType,
                        classTeacher = req.classTeacher,
                        studentId = req.studentId,
                        role = req.role
                    )
                    if (updated != null) {
                        call.respond(HttpStatusCode.OK, updated)
                    } else {
                        call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Benutzer nicht gefunden."))
                    }
                } catch (e: IllegalArgumentException) {
                    call.respond(HttpStatusCode.Conflict, SimpleApiResponse(false, e.message ?: "Konflikt beim Aktualisieren des Benutzers."))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Fehler beim Aktualisieren des Benutzers: ${e.message}"))
                }
            }

            delete("/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val id = call.parameters["id"]
                if (id.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt."))
                    return@delete
                }
                val success = UserRepository.deleteUser(id)
                if (success) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Benutzer erfolgreich gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Benutzer nicht gefunden."))
                }
            }

            post("/{id}/password") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val id = call.parameters["id"]
                if (id.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt."))
                    return@post
                }
                val req = runCatching { call.receive<AdminResetPasswordRequest>() }.getOrElse {
                    AdminResetPasswordRequest("")
                }
                val finalNewPassword = if (req.newPassword.isNotBlank()) {
                    if (req.newPassword.trim().length < 6) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Das neue Passwort muss mindestens 6 Zeichen lang sein."))
                        return@post
                    }
                    req.newPassword.trim()
                } else {
                    PasswordHasher.generateInitialPassword()
                }
                val success = UserRepository.resetPassword(id, finalNewPassword)
                if (success) {
                    val updatedUser = UserRepository.findById(id)
                    call.respond(HttpStatusCode.OK, updatedUser?.toDto() ?: SimpleApiResponse(true, "Passwort erfolgreich zurückgesetzt."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Benutzer nicht gefunden."))
                }
            }

            post("/{id}/reset-2fa") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val id = call.parameters["id"]
                if (id.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt."))
                    return@post
                }
                val success = UserRepository.disableTwoFactor(id)
                if (success) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "2FA wurde erfolgreich zurückgesetzt."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Benutzer nicht gefunden."))
                }
            }
        }

        // Check stats
        get("/stats") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                return@get
            }

            val runtime = Runtime.getRuntime()
            val stats = ServerStatsResponse(
                status = "ONLINE",
                totalUsers = UserRepository.countUsers(),
                totalTasks = TaskRepository.countTasks(),
                totalSubstitutions = SubstitutionServerRepository.getCount(),
                substitutionsLastUpdated = SubstitutionServerRepository.getLastUpdated(),
                uptimeMillis = System.currentTimeMillis() - serverStartTime,
                freeMemoryMb = runtime.freeMemory() / (1024 * 1024),
                totalMemoryMb = runtime.totalMemory() / (1024 * 1024)
            )
            call.respond(HttpStatusCode.OK, stats)
        }

        // Vertretungsplan (Substitutions) Management
        get("/substitutions") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                return@get
            }
            val entries = SubstitutionServerRepository.getAll()
            call.respond(HttpStatusCode.OK, entries)
        }

        post("/substitutions/entry") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                return@post
            }
            val entry = runCatching { call.receive<SubstitutionEntry>() }.getOrElse {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültiger Vertretungseintrag."))
                return@post
            }
            val entryToSave = if (entry.id.isBlank()) {
                entry.copy(id = "sub_${System.currentTimeMillis()}_${(1000..9999).random()}")
            } else {
                entry
            }
            val success = SubstitutionServerRepository.addOrUpdateEntry(entryToSave)
            if (success) {
                TaskWebSocketManager.broadcastSubstitutionUpdate(reason = "entry_saved")
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Eintrag erfolgreich gespeichert."))
            } else {
                call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Fehler beim Speichern des Eintrags."))
            }
        }

        delete("/substitutions/{id}") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                return@delete
            }
            val id = call.parameters["id"]
            if (id.isNullOrBlank()) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt."))
                return@delete
            }
            val success = SubstitutionServerRepository.deleteById(id)
            if (success) {
                TaskWebSocketManager.broadcastSubstitutionUpdate(reason = "entry_deleted")
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Eintrag erfolgreich gelöscht."))
            } else {
                call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Eintrag nicht gefunden."))
            }
        }

        // Upload / Update Substitutions (Vertretungsplan)
        post("/substitutions") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich (X-Admin-Key Header oder Admin-JWT)."))
                return@post
            }

            val rawText = call.receiveText()
            if (rawText.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Anfrage-Body ist leer."))
                return@post
            }

            try {
                val entries = jsonParser.decodeFromString<List<SubstitutionEntry>>(rawText)
                val count = SubstitutionServerRepository.replaceEntries(entries, rawText)
                TaskWebSocketManager.broadcastSubstitutionUpdate(reason = "substitutions_uploaded", count = count)
                call.respond(HttpStatusCode.OK, AdminStatusResponse(
                    success = true,
                    message = "Vertretungsplan erfolgreich aktualisiert ($count Einträge gespeichert).",
                    entriesCount = count,
                    timestamp = System.currentTimeMillis()
                ))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Fehler beim Parsen der JSON-Daten: ${e.message}"))
            }
        }

        // Clear / Delete old Substitutions
        delete("/substitutions") {
            if (!verifyAdminAccess(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                return@delete
            }

            val olderThan = call.request.queryParameters["olderThan"]
            val deleted = if (!olderThan.isNullOrBlank()) {
                SubstitutionServerRepository.deleteOlderThan(olderThan)
            } else {
                SubstitutionServerRepository.clearAll()
            }

            TaskWebSocketManager.broadcastSubstitutionUpdate(reason = "substitutions_cleared", count = deleted)
            call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "$deleted Einträge gelöscht."))
        }

        // Timetable (Stundenplan) & Gemini AI Scan
        route("/timetable") {
            get("/classes") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val list = TimetableServerRepository.getAllClassesWithTimetables()
                call.respond(HttpStatusCode.OK, list)
            }

            get("/{className}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val className = call.parameters["className"]
                if (className.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Klassenname fehlt."))
                    return@get
                }
                val dto = TimetableServerRepository.getClassTimetable(className)
                call.respond(HttpStatusCode.OK, dto)
            }

            delete("/{className}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val className = call.parameters["className"]
                if (className.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Klassenname fehlt."))
                    return@delete
                }
                val success = TimetableServerRepository.deleteClassTimetable(className)
                if (success) {
                    TaskWebSocketManager.broadcastTimetableUpdate(className)
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Stundenplan für Klasse $className gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Stundenplan nicht gefunden."))
                }
            }

            post {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }

                val rawText = call.receiveText()
                if (rawText.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Anfrage-Body ist leer."))
                    return@post
                }

                try {
                    val timetableDto = jsonParser.decodeFromString<ClassTimetableDto>(rawText)
                    val count = TimetableServerRepository.saveClassTimetable(
                        className = timetableDto.className,
                        days = timetableDto.days,
                        validFor = timetableDto.validFor,
                        rawJsonContent = rawText
                    )
                    TaskWebSocketManager.broadcastTimetableUpdate(timetableDto.className)
                    call.respond(HttpStatusCode.OK, AdminStatusResponse(
                        success = true,
                        message = "Stundenplan für Klasse ${timetableDto.className} erfolgreich gespeichert ($count Stunden hinterlegt).",
                        entriesCount = count,
                        timestamp = System.currentTimeMillis()
                    ))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Fehler beim Parsen des Stundenplans: ${e.message}"))
                }
            }

            post("/gemini-scan") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }

                val req = runCatching { call.receive<de.kjltowinkler.msapp.data.sync.GeminiTimetableScanRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = false,
                        message = "Ungültige Anfrage-Daten für den KI-Scan: ${it.message}"
                    ))
                    return@post
                }

                if (req.imageBase64.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = false,
                        message = "Kein Bild übergeben."
                    ))
                    return@post
                }

                if (req.className.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = false,
                        message = "Bitte gib eine Klasse an (z. B. '09AR')."
                    ))
                    return@post
                }

                try {
                    val timetable = de.kjltowinkler.msapp.server.service.GeminiTimetableService.analyzeTimetableImage(
                        imageBase64 = req.imageBase64,
                        mimeType = req.mimeType,
                        className = req.className,
                        validFor = req.validFor,
                        apiKeyOverride = req.apiKey
                    )

                    if (req.autoSave) {
                        TimetableServerRepository.saveClassTimetable(
                            className = timetable.className,
                            days = timetable.days,
                            validFor = timetable.validFor
                        )
                        TaskWebSocketManager.broadcastTimetableUpdate(timetable.className)
                    }

                    call.respond(HttpStatusCode.OK, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = true,
                        message = "Stundenplan für Klasse ${timetable.className} erfolgreich per Gemini KI analysiert.",
                        timetable = timetable
                    ))
                } catch (e: IllegalArgumentException) {
                    call.respond(HttpStatusCode.BadRequest, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = false,
                        message = e.message ?: "Ungültige Anfrage."
                    ))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.InternalServerError, de.kjltowinkler.msapp.data.sync.GeminiTimetableScanResponse(
                        success = false,
                        message = "KI-Scan fehlgeschlagen: ${e.message}"
                    ))
                }
            }
        }

        // Teacher Avatars
        route("/teachers") {
            post("/{code}/avatar") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val code = call.parameters["code"]?.trim()
                if (code.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Lehrerkürzel fehlt."))
                    return@post
                }

                val maxSizeBytes = 5 * 1024 * 1024 // 5 MB
                val contentType = call.request.contentType()

                val (bytes, detectedExt) = if (contentType.match(ContentType.MultiPart.FormData)) {
                    var uploadedBytes: ByteArray? = null
                    val multipart = call.receiveMultipart(formFieldLimit = maxSizeBytes.toLong() + 64 * 1024)
                    multipart.forEachPart { part ->
                        if (part is PartData.FileItem && uploadedBytes == null) {
                            uploadedBytes = part.provider().toByteArray()
                        }
                        part.dispose()
                    }
                    val nonNullBytes = uploadedBytes
                    if (nonNullBytes == null || nonNullBytes.isEmpty()) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Keine Bilddatei empfangen."))
                        return@post
                    }
                    val detected = detectImageExtension(nonNullBytes)
                    if (detected == null) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültiges Bildformat. Erlaubt sind JPG, PNG und WebP."))
                        return@post
                    }
                    nonNullBytes to detected
                } else {
                    val rawBytes = call.receiveChannel().toByteArray()
                    if (rawBytes.isEmpty()) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Keine Bilddaten empfangen."))
                        return@post
                    }
                    val detected = detectImageExtension(rawBytes)
                    if (detected == null) {
                        call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültiges Bildformat. Erlaubt sind JPG, PNG und WebP."))
                        return@post
                    }
                    rawBytes to detected
                }

                if (bytes.size > maxSizeBytes) {
                    call.respond(HttpStatusCode.PayloadTooLarge, SimpleApiResponse(false, "Das Profilbild darf maximal 5 MB groß sein."))
                    return@post
                }

                try {
                    val avatarUrl = TimetableServerRepository.saveTeacherAvatar(code, detectedExt, bytes)
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, avatarUrl))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Fehler beim Speichern: ${e.message}"))
                }
            }

            delete("/{code}/avatar") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val code = call.parameters["code"]?.trim()
                if (code.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Lehrerkürzel fehlt."))
                    return@delete
                }
                TimetableServerRepository.deleteTeacherAvatar(code)
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Lehrer-Profilbild entfernt."))
            }

            post("/sync-website-avatars") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                try {
                    val result = TimetableServerRepository.syncAvatarsFromSchoolWebsite()
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, result))
                } catch (e: Exception) {
                    call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Import fehlgeschlagen: ${e.message}"))
                }
            }
        }

        // Configuration & Gemini API Key
        route("/config") {
            get("/gemini-key") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val hasKey = de.kjltowinkler.msapp.server.service.GeminiTimetableService.hasApiKey()
                val masked = de.kjltowinkler.msapp.server.service.GeminiTimetableService.getMaskedApiKey()
                call.respond(HttpStatusCode.OK, de.kjltowinkler.msapp.data.sync.GeminiKeyConfig(hasKey, masked))
            }

            get("/gemini-models") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val models = de.kjltowinkler.msapp.server.service.GeminiTimetableService.getAvailableModels()
                call.respond(HttpStatusCode.OK, models)
            }

            post("/gemini-key") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val req = runCatching { call.receive<de.kjltowinkler.msapp.data.sync.SetGeminiKeyRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültiger API-Key Request."))
                    return@post
                }
                if (req.apiKey.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Der API-Key darf nicht leer sein."))
                    return@post
                }
                de.kjltowinkler.msapp.server.service.GeminiTimetableService.saveApiKey(req.apiKey)
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Gemini API-Key erfolgreich gespeichert."))
            }
        }

        // Schulportal Sync & Status
        route("/schulportal") {
            get("/status") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                call.respond(HttpStatusCode.OK, de.kjltowinkler.msapp.server.service.SchulportalSyncService.getStatus())
            }

            post("/settings") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val req = runCatching { call.receive<de.kjltowinkler.msapp.server.service.SetSchulportalSettingsRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Einstellungen."))
                    return@post
                }
                de.kjltowinkler.msapp.server.service.SchulportalSyncService.saveSettings(req)
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Sync-Einstellungen gespeichert."))
            }

            get("/accounts") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                call.respond(HttpStatusCode.OK, de.kjltowinkler.msapp.server.service.SchulportalSyncService.getAccounts())
            }

            post("/accounts") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val req = runCatching { call.receive<de.kjltowinkler.msapp.server.service.SaveSchulportalAccountRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Zugangsdaten."))
                    return@post
                }
                val saveResult = de.kjltowinkler.msapp.server.service.SchulportalSyncService.saveAccount(req)
                if (saveResult.isFailure) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, saveResult.exceptionOrNull()?.message ?: "Fehler beim Speichern."))
                    return@post
                }
                val saved = saveResult.getOrThrow()
                val syncResult = de.kjltowinkler.msapp.server.service.SchulportalSyncService.syncAccount(saved.id, force = true)
                if (syncResult.isSuccess) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Zugang für Klasse ${saved.className} gespeichert und ${syncResult.getOrNull()} Einträge synchronisiert."))
                } else {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Zugang für Klasse ${saved.className} gespeichert. Sync-Hinweis: ${syncResult.exceptionOrNull()?.message}"))
                }
            }

            put("/accounts/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@put
                }
                val id = call.parameters["id"] ?: ""
                val req = runCatching { call.receive<de.kjltowinkler.msapp.server.service.SaveSchulportalAccountRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Zugangsdaten."))
                    return@put
                }
                val saveResult = de.kjltowinkler.msapp.server.service.SchulportalSyncService.saveAccount(req.copy(id = id))
                if (saveResult.isFailure) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, saveResult.exceptionOrNull()?.message ?: "Fehler beim Speichern."))
                    return@put
                }
                val saved = saveResult.getOrThrow()
                call.respond(HttpStatusCode.OK, saved)
            }

            delete("/accounts/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val id = call.parameters["id"] ?: ""
                val ok = de.kjltowinkler.msapp.server.service.SchulportalSyncService.deleteAccount(id)
                if (ok) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Schulportal-Zugang gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Zugang nicht gefunden."))
                }
            }

            post("/accounts/{id}/sync") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val id = call.parameters["id"] ?: ""
                val result = de.kjltowinkler.msapp.server.service.SchulportalSyncService.syncAccount(id, force = true)
                if (result.isSuccess) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Klasse synchronisiert (${result.getOrNull() ?: 0} Einträge gesamt)."))
                } else {
                    call.respond(HttpStatusCode.BadGateway, SimpleApiResponse(false, result.exceptionOrNull()?.message ?: "Synchronisation fehlgeschlagen."))
                }
            }

            post("/credentials") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val req = runCatching { call.receive<de.kjltowinkler.msapp.server.service.SetSchulportalCredentialsRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Anmeldedaten."))
                    return@post
                }
                de.kjltowinkler.msapp.server.service.SchulportalSyncService.saveCredentials(req)
                val syncResult = de.kjltowinkler.msapp.server.service.SchulportalSyncService.syncNow()
                if (syncResult.isSuccess) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Schulportal-Zugangsdaten gespeichert und ${syncResult.getOrNull()} Einträge synchronisiert."))
                } else {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Zugangsdaten gespeichert. Erste Synchronisation: ${syncResult.exceptionOrNull()?.message}"))
                }
            }

            post("/sync") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val result = de.kjltowinkler.msapp.server.service.SchulportalSyncService.syncNow(force = true)
                if (result.isSuccess) {
                    val count = result.getOrNull() ?: 0
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Synchronisation erfolgreich ($count Einträge)."))
                } else {
                    val err = result.exceptionOrNull()?.message ?: "Unbekannter Fehler"
                    call.respond(HttpStatusCode.BadGateway, SimpleApiResponse(false, "Synchronisation fehlgeschlagen: $err"))
                }
            }
        }

        // Schulaufgaben (School Tasks) Management
        route("/school-tasks") {
            get {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val tasks = SchoolTaskRepository.getAllSchoolTasks()
                call.respond(HttpStatusCode.OK, tasks)
            }

            post {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val task = runCatching { call.receive<SchoolTaskItem>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Schulaufgabendaten."))
                    return@post
                }
                if (task.title.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Titel der Schulaufgabe darf nicht leer sein."))
                    return@post
                }
                val saved = SchoolTaskRepository.upsertSchoolTask(task)
                TaskWebSocketManager.broadcastTaskUpdate(reason = "school_task_updated")
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Schulaufgabe '${saved.title}' erfolgreich gespeichert."))
            }

            delete("/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val taskId = call.parameters["id"]
                if (taskId.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Aufgaben-ID fehlt."))
                    return@delete
                }
                val deleted = SchoolTaskRepository.deleteSchoolTask(taskId)
                if (deleted) {
                    TaskWebSocketManager.broadcastTaskUpdate(reason = "school_task_deleted")
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Schulaufgabe erfolgreich gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Schulaufgabe nicht gefunden."))
                }
            }
        }

        // Klausurtermine (School Exams) Management
        route("/school-exams") {
            get {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val exams = de.kjltowinkler.msapp.server.repository.ExamServerRepository.getAllSchoolExams()
                call.respond(HttpStatusCode.OK, exams)
            }

            post {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val exam = runCatching { call.receive<de.kjltowinkler.msapp.data.exam.SchoolExamItem>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Klausurdaten."))
                    return@post
                }
                if (exam.title.isBlank() && exam.subject.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Fach oder Titel darf nicht leer sein."))
                    return@post
                }
                val effective = if (exam.title.isBlank()) exam.copy(title = "Klausur ${exam.subject.trim()}") else exam
                val saved = de.kjltowinkler.msapp.server.repository.ExamServerRepository.upsertSchoolExam(effective)
                runCatching {
                    val newsId = "news_school_exam_${saved.id}"
                    val formattedDate = saved.date.trim().let { raw ->
                        val parts = raw.split("-")
                        if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else raw
                    }
                    val dateWithTime = listOf(formattedDate, saved.time.trim())
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    val descParts = buildList {
                        if (saved.subject.isNotBlank()) add("Fach: ${saved.subject.trim()}")
                        if (saved.targetClass.isNotBlank()) add("Klasse ${saved.targetClass.trim()}")
                        if (saved.room.isNotBlank()) add("Raum ${saved.room.trim()}")
                        if (saved.description.isNotBlank()) add(saved.description.trim())
                    }
                    val subjectTag = saved.subject.trim().ifBlank { saved.title.trim() }
                    val examNews = de.kjltowinkler.msapp.data.news.NewsItem(
                        id = newsId,
                        title = saved.title,
                        description = descParts.joinToString(" • "),
                        imageUrl = "res:subject:$subjectTag",
                        type = de.kjltowinkler.msapp.data.news.NewsType.ANNOUNCEMENT,
                        dateText = dateWithTime,
                        timestamp = System.currentTimeMillis(),
                        author = saved.creatorName.ifBlank { "Schulleitung" },
                        isFeatured = true
                    )
                    val existingNews = de.kjltowinkler.msapp.server.repository.NewsServerRepository.getById(newsId)
                    if (existingNews != null) {
                        de.kjltowinkler.msapp.server.repository.NewsServerRepository.update(
                            examNews.copy(createdAt = existingNews.createdAt)
                        )
                    } else {
                        de.kjltowinkler.msapp.server.repository.NewsServerRepository.create(examNews)
                    }
                }
                TaskWebSocketManager.broadcastTaskUpdate(reason = "exams_synced")
                call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Klausurtermin '${saved.title}' erfolgreich gespeichert."))
            }

            delete("/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val examId = call.parameters["id"]
                if (examId.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Klausur-ID fehlt."))
                    return@delete
                }
                val deleted = de.kjltowinkler.msapp.server.repository.ExamServerRepository.deleteSchoolExam(examId)
                if (deleted) {
                    runCatching {
                        de.kjltowinkler.msapp.server.repository.NewsServerRepository.delete("news_school_exam_$examId")
                    }
                    TaskWebSocketManager.broadcastTaskUpdate(reason = "exams_synced")
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Klausurtermin erfolgreich gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Klausurtermin nicht gefunden."))
                }
            }
        }

        // Kurs-Verwaltung (Kurse mit Zeitplänen, WPU, A/B-Woche) & Kurs-Zuweisung pro Nutzer
        route("/courses") {
            get {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val list = de.kjltowinkler.msapp.server.repository.CourseServerRepository.getAllCatalogCourses()
                call.respond(HttpStatusCode.OK, list)
            }

            post {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@post
                }
                val item = runCatching {
                    call.receive<de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem>()
                }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Kursdaten: ${it.message}"))
                    return@post
                }
                if (item.subject.isBlank() && item.name.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Fach oder Kursname ist erforderlich."))
                    return@post
                }
                val saved = de.kjltowinkler.msapp.server.repository.CourseServerRepository.upsertCatalogCourse(item)
                call.respond(HttpStatusCode.OK, saved)
            }

            delete("/{id}") {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@delete
                }
                val id = call.parameters["id"]
                if (id.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Kurs-ID fehlt."))
                    return@delete
                }
                val deleted = de.kjltowinkler.msapp.server.repository.CourseServerRepository.deleteCatalogCourse(id)
                if (deleted) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Kurs gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Kurs nicht gefunden."))
                }
            }
        }

        route("/users/{id}/courses") {
            get {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@get
                }
                val userId = call.parameters["id"]
                if (userId.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Benutzer-ID fehlt."))
                    return@get
                }
                val courses = de.kjltowinkler.msapp.server.repository.CourseServerRepository.getUserCourses(userId)
                call.respond(HttpStatusCode.OK, courses)
            }

            put {
                if (!verifyAdminAccess(call)) {
                    call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                    return@put
                }
                val userId = call.parameters["id"]
                if (userId.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Benutzer-ID fehlt."))
                    return@put
                }
                val req = runCatching { call.receive<AdminUserCoursesRequest>() }.getOrElse {
                    call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Kurszuordnung."))
                    return@put
                }
                val assigned = de.kjltowinkler.msapp.server.repository.CourseServerRepository.assignCatalogCoursesToUser(
                    userId = userId,
                    courseIds = req.courseIds
                )
                call.respond(HttpStatusCode.OK, assigned)
            }
        }

        // Schüleraufgaben unterliegen dem Datenschutz (DSGVO) und sind für Administratoren nicht einsehbar.
        route("/user-tasks") {
            get {
                call.respond(
                    HttpStatusCode.Forbidden,
                    SimpleApiResponse(false, "Schüleraufgaben unterliegen dem Datenschutz (DSGVO) und sind für Administratoren nicht einsehbar.")
                )
            }

            delete("/{id}") {
                call.respond(
                    HttpStatusCode.Forbidden,
                    SimpleApiResponse(false, "Schüleraufgaben unterliegen dem Datenschutz (DSGVO) und sind für Administratoren nicht einsehbar.")
                )
            }
        }
    }
}
