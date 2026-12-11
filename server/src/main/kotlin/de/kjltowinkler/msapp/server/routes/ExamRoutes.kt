package de.kjltowinkler.msapp.server.routes

import de.kjltowinkler.msapp.data.auth.SimpleApiResponse
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.exam.SchoolExamItem
import de.kjltowinkler.msapp.data.exam.SyncExamsRequest
import de.kjltowinkler.msapp.server.repository.ExamServerRepository
import de.kjltowinkler.msapp.server.repository.UserRepository
import de.kjltowinkler.msapp.server.websocket.TaskWebSocketManager
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.*

fun Route.examRoutes() {
    authenticate("auth-jwt") {
        route("/api/exams") {

            get {
                val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                    ?: return@get call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                val exams = ExamServerRepository.getExams(userId)
                call.respond(HttpStatusCode.OK, exams)
            }

            post {
                val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                val exam = runCatching { call.receive<ExamItem>() }.getOrElse {
                    return@post call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Klausurdaten"))
                }
                val saved = ExamServerRepository.upsertExam(userId, exam)
                val origin = call.request.headers["X-Client-Instance-Id"]
                TaskWebSocketManager.notifyTaskUpdate(userId, "exam_created", origin)
                call.respond(HttpStatusCode.Created, saved)
            }

            put("/{id}") {
                val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                    ?: return@put call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                val examId = call.parameters["id"]
                    ?: return@put call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt"))
                val exam = runCatching { call.receive<ExamItem>() }.getOrElse {
                    return@put call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Klausurdaten"))
                }
                val toSave = if (exam.id == examId) exam else exam.copy(id = examId)
                val saved = ExamServerRepository.upsertExam(userId, toSave)
                val origin = call.request.headers["X-Client-Instance-Id"]
                TaskWebSocketManager.notifyTaskUpdate(userId, "exam_updated", origin)
                call.respond(HttpStatusCode.OK, saved)
            }

            delete("/{id}") {
                val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                    ?: return@delete call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                val examId = call.parameters["id"]
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt"))
                val deleted = ExamServerRepository.deleteExam(userId, examId)
                if (deleted) {
                    val origin = call.request.headers["X-Client-Instance-Id"]
                    TaskWebSocketManager.notifyTaskUpdate(userId, "exam_deleted", origin)
                    call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Klausurtermin gelöscht"))
                } else {
                    call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Klausurtermin nicht gefunden"))
                }
            }

            post("/sync") {
                val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                val req = runCatching { call.receive<SyncExamsRequest>() }.getOrElse {
                    return@post call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Sync-Anfrage"))
                }
                val result = ExamServerRepository.syncExams(userId, req.exams, req.deletedExamIds)
                val origin = call.request.headers["X-Client-Instance-Id"]
                TaskWebSocketManager.notifyTaskUpdate(userId, "exams_synced", origin)
                call.respond(HttpStatusCode.OK, result)
            }

            // Offizielle Klassenarbeiten / Klausuren für eine ganze Klasse (Admin/Lehrkraft)
            route("/class") {
                get {
                    val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                        ?: return@get call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                    val user = UserRepository.findById(userId)
                    val targetClass = call.request.queryParameters["className"] ?: user?.className ?: "09AR"
                    val list = ExamServerRepository.getSchoolExamsForClass(targetClass)
                    call.respond(HttpStatusCode.OK, list)
                }

                post {
                    val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                        ?: return@post call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                    val user = UserRepository.findById(userId)
                    val role = user?.role?.uppercase() ?: "USER"
                    if (role != "ADMIN" && role != "TEACHER") {
                        return@post call.respond(
                            HttpStatusCode.Forbidden,
                            SimpleApiResponse(false, "Nur Lehrkräfte oder Admins können Klassenarbeiten für die ganze Klasse eintragen.")
                        )
                    }
                    val req = runCatching { call.receive<SchoolExamItem>() }.getOrElse {
                        return@post call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "Ungültige Klassenarbeitsdaten"))
                    }
                    val saved = ExamServerRepository.upsertSchoolExam(
                        req.copy(
                            targetClass = req.targetClass.ifBlank { user?.className ?: "09AR" },
                            creatorName = req.creatorName.ifBlank { user?.fullName ?: "Lehrkraft" }
                        )
                    )
                    TaskWebSocketManager.broadcastTaskUpdate("exams_synced")
                    call.respond(HttpStatusCode.Created, saved)
                }

                delete("/{id}") {
                    val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                        ?: return@delete call.respond(HttpStatusCode.Unauthorized, SimpleApiResponse(false, "Nicht autorisiert"))
                    val user = UserRepository.findById(userId)
                    val role = user?.role?.uppercase() ?: "USER"
                    if (role != "ADMIN" && role != "TEACHER") {
                        return@delete call.respond(
                            HttpStatusCode.Forbidden,
                            SimpleApiResponse(false, "Keine Berechtigung zum Löschen von Klassenarbeiten.")
                        )
                    }
                    val examId = call.parameters["id"]
                        ?: return@delete call.respond(HttpStatusCode.BadRequest, SimpleApiResponse(false, "ID fehlt"))
                    val deleted = ExamServerRepository.deleteSchoolExam(examId)
                    if (deleted) {
                        TaskWebSocketManager.broadcastTaskUpdate("exams_synced")
                        call.respond(HttpStatusCode.OK, SimpleApiResponse(true, "Klassenarbeit gelöscht"))
                    } else {
                        call.respond(HttpStatusCode.NotFound, SimpleApiResponse(false, "Klassenarbeit nicht gefunden"))
                    }
                }
            }
        }
    }
}
