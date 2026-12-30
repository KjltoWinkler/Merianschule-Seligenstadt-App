package de.kjltowinkler.msapp.server.routes

import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.auth.SimpleApiResponse
import de.kjltowinkler.msapp.server.config.ServerConfig
import de.kjltowinkler.msapp.server.database.SchoolInfo
import de.kjltowinkler.msapp.server.database.SchoolManager
import de.kjltowinkler.msapp.server.database.withSchool
import de.kjltowinkler.msapp.server.repository.UserRepository
import de.kjltowinkler.msapp.server.security.JwtService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

private val schoolSearchJson = Json { ignoreUnknownKeys = true }

@Serializable
data class SchoolSuggestion(
    val name: String,
    val street: String = "",
    val housenumber: String = "",
    val postcode: String = "",
    val city: String = "",
    val state: String = "",
    val country: String = "",
    val displayAddress: String = ""
)

@Serializable
data class CreateSchoolRequest(
    val id: String? = null,
    val name: String,
    val shortName: String = "",
    val city: String = "",
    val schoolTypes: String = "Hauptschule,Realschule,Gymnasium",
    val schulportalId: String = "",
    val createDefaultAdmin: Boolean = true,
    val adminUsername: String = "admin",
    val adminPassword: String = ""
)

@Serializable
data class UpdateSchoolRequest(
    val name: String,
    val shortName: String = "",
    val city: String = "",
    val schoolTypes: String = "Hauptschule,Realschule,Gymnasium",
    val schulportalId: String = ""
)

@Serializable
data class SchoolListResponse(
    val schools: List<SchoolInfo>,
    val defaultSchoolId: String = SchoolManager.DEFAULT_SCHOOL_ID
)

fun hasValidGlobalAdminKey(call: ApplicationCall): Boolean {
    val provided = call.request.header("X-Admin-Key") ?: return false
    val expected = ServerConfig.adminKey
    if (expected.isBlank()) return false
    return MessageDigest.isEqual(
        provided.toByteArray(Charsets.UTF_8),
        expected.toByteArray(Charsets.UTF_8)
    )
}

fun isAdminAuthorized(call: ApplicationCall): Boolean {
    if (hasValidGlobalAdminKey(call)) {
        return true
    }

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

fun ApplicationCall.explicitRequestedSchoolId(): String? =
    request.header("X-School-Id")?.trim()?.takeIf { it.isNotBlank() }
        ?: request.queryParameters["schoolId"]?.trim()?.takeIf { it.isNotBlank() }

fun ApplicationCall.resolveSchoolId(explicitSchoolId: String? = null): String {
    val candidate = explicitSchoolId?.takeIf { it.isNotBlank() } ?: explicitRequestedSchoolId()
    return candidate?.trim() ?: SchoolManager.DEFAULT_SCHOOL_ID
}

suspend fun ApplicationCall.withResolvedSchool(
    explicitSchoolId: String? = null,
    block: suspend (String) -> Unit
) {
    val schoolId = resolveSchoolId(explicitSchoolId)
    if (schoolId != SchoolManager.DEFAULT_SCHOOL_ID && !SchoolManager.exists(schoolId)) {
        respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Schule '$schoolId' nicht gefunden."))
        return
    }
    withSchool(schoolId) {
        block(schoolId)
    }
}

suspend fun ApplicationCall.withJwtSchool(
    block: suspend (userId: String, schoolId: String) -> Unit
) {
    val principal = principal<JWTPrincipal>()
    val userId = principal?.payload?.getClaim("userId")?.asString()
    if (userId.isNullOrBlank()) {
        respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Ungültiges Token."))
        return
    }
    val schoolId = principal.payload.getClaim("schoolId").asString()?.takeIf { it.isNotBlank() }
        ?: SchoolManager.DEFAULT_SCHOOL_ID
    withSchool(schoolId) {
        block(userId, schoolId)
    }
}

fun Route.schoolRoutes() {
    // Public school directory for apps & login
    get("/api/schools") {
        val schools = SchoolManager.listSchools()
        call.respond(HttpStatusCode.OK, SchoolListResponse(schools = schools))
    }

    route("/api/admin/schools") {
        get("/search") {
            if (!isAdminAuthorized(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                return@get
            }
            val q = call.request.queryParameters["q"]?.trim() ?: ""
            val city = call.request.queryParameters["city"]?.trim() ?: ""
            val combined = listOf(q, city).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (combined.length < 2) {
                call.respond(HttpStatusCode.OK, emptyList<SchoolSuggestion>())
                return@get
            }

            try {
                val encoded = URLEncoder.encode(combined, Charsets.UTF_8)
                val url = "https://photon.komoot.io/api/?q=$encoded&osm_tag=amenity:school&lang=de&limit=12"
                val client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(6))
                    .build()
                val req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "NotesPlus-AdminPanel/1.0")
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build()
                val res = client.send(req, HttpResponse.BodyHandlers.ofString())
                if (res.statusCode() !in 200..299) {
                    call.respond(HttpStatusCode.OK, emptyList<SchoolSuggestion>())
                    return@get
                }

                val root = schoolSearchJson.parseToJsonElement(res.body()).jsonObject
                val features = root["features"]?.jsonArray ?: emptyList()
                val seen = HashSet<String>()
                val suggestions = mutableListOf<SchoolSuggestion>()

                for (feature in features) {
                    val props = feature.jsonObject["properties"]?.jsonObject ?: continue
                    val name = props["name"]?.jsonPrimitive?.content?.trim() ?: continue
                    if (name.isBlank()) continue
                    val street = props["street"]?.jsonPrimitive?.content?.trim() ?: ""
                    val housenumber = props["housenumber"]?.jsonPrimitive?.content?.trim() ?: ""
                    val postcode = props["postcode"]?.jsonPrimitive?.content?.trim() ?: ""
                    val resCity = props["city"]?.jsonPrimitive?.content?.trim()
                        ?: props["town"]?.jsonPrimitive?.content?.trim()
                        ?: props["village"]?.jsonPrimitive?.content?.trim()
                        ?: props["county"]?.jsonPrimitive?.content?.trim()
                        ?: ""
                    val state = props["state"]?.jsonPrimitive?.content?.trim() ?: ""
                    val country = props["country"]?.jsonPrimitive?.content?.trim() ?: ""

                    val dedupeKey = "${name.lowercase()}|${resCity.lowercase()}|$postcode"
                    if (!seen.add(dedupeKey)) continue

                    val streetPart = listOf(street, housenumber).filter { it.isNotBlank() }.joinToString(" ")
                    val cityPart = listOf(postcode, resCity).filter { it.isNotBlank() }.joinToString(" ")
                    val displayAddress = listOf(streetPart, cityPart, state)
                        .filter { it.isNotBlank() }
                        .joinToString(", ")

                    suggestions.add(
                        SchoolSuggestion(
                            name = name,
                            street = street,
                            housenumber = housenumber,
                            postcode = postcode,
                            city = resCity,
                            state = state,
                            country = country,
                            displayAddress = displayAddress
                        )
                    )
                }
                call.respond(HttpStatusCode.OK, suggestions)
            } catch (_: Exception) {
                call.respond(HttpStatusCode.OK, emptyList<SchoolSuggestion>())
            }
        }

        get {
            if (!isAdminAuthorized(call)) {
                call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Admin-Authentifizierung erforderlich."))
                return@get
            }
            val schools = SchoolManager.listSchools()
            call.respond(HttpStatusCode.OK, schools)
        }

        post {
            if (!hasValidGlobalAdminKey(call)) {
                call.respond(HttpStatusCode.Forbidden, SimpleApiResponse(false, "Super-Admin-Key (X-Admin-Key) erforderlich, um Schulen anzulegen."))
                return@post
            }
            val req = runCatching { call.receive<CreateSchoolRequest>() }.getOrElse {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Schuldaten."))
                return@post
            }

            if (req.name.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Der Schulname ist erforderlich."))
                return@post
            }

            try {
                val school = SchoolManager.createSchool(
                    requestedId = req.id,
                    name = req.name,
                    shortName = req.shortName,
                    city = req.city,
                    schoolTypes = req.schoolTypes,
                    schulportalId = req.schulportalId
                )

                if (req.createDefaultAdmin) {
                    val adminUser = req.adminUsername.trim().ifBlank { "admin" }
                    val adminPw = req.adminPassword.trim().ifBlank {
                        System.getenv("ADMIN_DEFAULT_PASSWORD")?.takeIf { it.isNotBlank() }
                            ?: throw IllegalArgumentException("adminPassword oder ADMIN_DEFAULT_PASSWORD muss gesetzt sein.")
                    }
                    withSchool(school.id) {
                        UserRepository.createUser(
                            RegisterRequest(
                                username = adminUser,
                                email = "$adminUser@${school.id}.local",
                                password = adminPw,
                                fullName = "Administrator (${school.shortName.ifBlank { school.name }})",
                                className = "Schulleitung",
                                schoolType = "Verwaltung",
                                classTeacher = "Schulleitung"
                            ),
                            role = "ADMIN"
                        )
                    }
                }

                call.respond(HttpStatusCode.Created, school)
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.Conflict, SimpleApiResponse(false, e.message ?: "Schule konnte nicht erstellt werden."))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, SimpleApiResponse(false, "Fehler beim Erstellen der Schule: ${e.message}"))
            }
        }

        put("/{id}") {
            if (!hasValidGlobalAdminKey(call)) {
                call.respond(HttpStatusCode.Forbidden, SimpleApiResponse(false, "Super-Admin-Key (X-Admin-Key) erforderlich, um Schulen zu bearbeiten."))
                return@put
            }
            val id = call.parameters["id"] ?: run {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Schul-ID fehlt."))
                return@put
            }
            val req = runCatching { call.receive<UpdateSchoolRequest>() }.getOrElse {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Schuldaten."))
                return@put
            }
            if (req.name.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Der Schulname ist erforderlich."))
                return@put
            }

            val updated = SchoolManager.updateSchool(
                id = id,
                name = req.name,
                shortName = req.shortName,
                city = req.city,
                schoolTypes = req.schoolTypes,
                schulportalId = req.schulportalId
            )
            if (updated == null) {
                call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Schule nicht gefunden."))
            } else {
                call.respond(HttpStatusCode.OK, updated)
            }
        }

        delete("/{id}") {
            if (!hasValidGlobalAdminKey(call)) {
                call.respond(HttpStatusCode.Forbidden, SimpleApiResponse(false, "Super-Admin-Key (X-Admin-Key) erforderlich, um Schulen zu löschen."))
                return@delete
            }
            val id = call.parameters["id"] ?: run {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Schul-ID fehlt."))
                return@delete
            }

            try {
                val deleted = SchoolManager.deleteSchool(id)
                if (deleted) {
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Schule '$id' und alle zugehörigen Daten wurden gelöscht."))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Schule nicht gefunden."))
                }
            } catch (e: IllegalArgumentException) {
                call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, e.message ?: "Schule kann nicht gelöscht werden."))
            }
        }
    }
}
