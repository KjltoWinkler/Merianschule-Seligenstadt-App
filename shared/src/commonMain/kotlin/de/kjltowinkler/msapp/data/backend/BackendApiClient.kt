package de.kjltowinkler.msapp.data.backend

import de.kjltowinkler.msapp.data.auth.*
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.sync.*
import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.data.task.TaskList
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@kotlinx.serialization.Serializable
data class SchoolInfoDto(
    val id: String,
    val name: String,
    val shortName: String = "",
    val city: String = "",
    val schoolTypes: String = "",
    val schulportalId: String = "",
    val isDefault: Boolean = false
)

@kotlinx.serialization.Serializable
data class SchoolListResponseDto(
    val schools: List<SchoolInfoDto> = emptyList(),
    val defaultSchoolId: String = "merianschule"
)

/**
 * Multiplatform Backend API Client für die Verbindung mit dem Ktor-Server.
 */
object BackendApiClient {

    private const val KEY_AUTH_TOKEN = "auth_token"
    private const val KEY_CURRENT_USER = "current_user"
    private const val KEY_SELECTED_SCHOOL_ID = "selected_school_id"
    const val DEFAULT_SCHOOL_ID = "merianschule"

    var serverUrl: String = "https://api.veloschulplaner.de"
        set(value) {
            field = value.trimEnd('/')
        }


    var authToken: String? = null
    var currentUser: UserProfileDto? = null
    var selectedSchoolId: String = DEFAULT_SCHOOL_ID
        private set
    var hasSavedSchoolSelection: Boolean = false
        private set

    fun selectSchool(schoolId: String) {
        val clean = schoolId.trim().ifBlank { DEFAULT_SCHOOL_ID }
        selectedSchoolId = clean
        hasSavedSchoolSelection = true
        runCatching { PlatformStorage.setString(KEY_SELECTED_SCHOOL_ID, clean) }
    }

    val isLoggedIn: Boolean
        get() = !authToken.isNullOrBlank()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    init {
        loadSavedSession()
    }

    fun loadSavedSession() {
        runCatching {
            val savedSchool = PlatformStorage.getString(KEY_SELECTED_SCHOOL_ID)
            if (!savedSchool.isNullOrBlank()) {
                selectedSchoolId = savedSchool
                hasSavedSchoolSelection = true
            }
            val token = PlatformStorage.getString(KEY_AUTH_TOKEN)
            val userJson = PlatformStorage.getString(KEY_CURRENT_USER)
            if (!token.isNullOrBlank()) {
                authToken = token
            }
            if (!userJson.isNullOrBlank()) {
                currentUser = json.decodeFromString<UserProfileDto>(userJson)
            }
        }
    }

    fun saveSession(token: String, user: UserProfileDto) {
        authToken = token
        currentUser = user
        PlatformStorage.setString(KEY_AUTH_TOKEN, token)
        PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(user))
    }

    fun clearSession() {
        stopRealtimeTaskUpdates()
        authToken = null
        currentUser = null
        PlatformStorage.remove(KEY_AUTH_TOKEN)
        PlatformStorage.remove(KEY_CURRENT_USER)
    }

    private val client = createPlatformHttpClient {
        install(WebSockets)
    }

    val httpClient: io.ktor.client.HttpClient get() = client

    val clientInstanceId: String = "inst_" + (100000..999999).random()

    private val clientScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var realTimeJob: Job? = null

    private var onTaskUpdateListener: (suspend () -> Unit)? = null
    private var onExamUpdateListener: (suspend () -> Unit)? = null
    var onInvitationReceivedListener: (suspend () -> Unit)? = null
    private var onSubstitutionUpdateListener: (suspend () -> Unit)? = null
    private var onSettingsUpdateListener: (suspend () -> Unit)? = null
    private var onTimetableUpdateListener: ((String?) -> Unit)? = null

    fun setTaskUpdateListener(listener: (suspend () -> Unit)?) {
        onTaskUpdateListener = listener
    }

    fun setSubstitutionUpdateListener(listener: (suspend () -> Unit)?) {
        onSubstitutionUpdateListener = listener
    }

    fun setSettingsUpdateListener(listener: (suspend () -> Unit)?) {
        onSettingsUpdateListener = listener
    }

    fun setTimetableUpdateListener(listener: ((String?) -> Unit)?) {
        onTimetableUpdateListener = listener
    }

    fun startRealtimeSettingsUpdates(onUpdate: suspend () -> Unit) {
        onSettingsUpdateListener = onUpdate
        startRealtimeConnection()
    }

    /**
     * Startet die permanente WebSocket-Verbindung für Aufgaben-Echtzeitaktualisierungen.
     * Sobald ein anderes Gerät eine Änderung vornimmt, wird [onUpdate] ausgeführt.
     */
    fun startRealtimeTaskUpdates(onUpdate: suspend () -> Unit) {
        onTaskUpdateListener = onUpdate
        startRealtimeConnection()
    }

    fun startRealtimeExamUpdates(onUpdate: suspend () -> Unit) {
        onExamUpdateListener = onUpdate
        startRealtimeConnection()
    }

    fun stopRealtimeExamUpdates() {
        onExamUpdateListener = null
    }

    fun startRealtimeConnection() {
        if (realTimeJob?.isActive == true) return
        realTimeJob = clientScope.launch {
            while (isActive) {
                try {
                    val token = authToken
                    val tokenQuery = if (!token.isNullOrBlank()) "?token=$token" else ""
                    val wsScheme = if (serverUrl.startsWith("https://")) "wss://" else "ws://"
                    val cleanHost = serverUrl.removePrefix("https://").removePrefix("http://")
                    val wsUrl = "$wsScheme$cleanHost/api/tasks/ws$tokenQuery"

                    client.webSocket(wsUrl) {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val text = frame.readText()
                                if (text.contains("tasks_updated", ignoreCase = true)) {
                                    val isOwnEcho = text.contains("\"origin\":\"$clientInstanceId\"")
                                    if (!isOwnEcho) {
                                        if (text.contains("exam", ignoreCase = true)) {
                                            onExamUpdateListener?.invoke()
                                            if (text.contains("exams_synced", ignoreCase = true)) {
                                                de.kjltowinkler.msapp.data.news.NewsRepository.loadNews(forceRefresh = true)
                                            }
                                        } else {
                                            onTaskUpdateListener?.invoke()
                                            if (text.contains("list_invitation", ignoreCase = true)) {
                                                onInvitationReceivedListener?.invoke()
                                            }
                                        }
                                    }
                                }
                                if (text.contains("substitutions_updated", ignoreCase = true)) {
                                    onSubstitutionUpdateListener?.invoke()
                                }
                                if (text.contains("timetable_updated", ignoreCase = true)) {
                                    val targetClass = Regex("\"className\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.getOrNull(1)
                                    onTimetableUpdateListener?.invoke(targetClass)
                                }
                                if (text.contains("settings_updated", ignoreCase = true)) {
                                    val isOwnEcho = text.contains("\"origin\":\"$clientInstanceId\"")
                                    if (!isOwnEcho) {
                                        onSettingsUpdateListener?.invoke()
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                    // Automatische Wiederverbindung bei Verbindungsverlust (z.B. Wechsel WLAN/Mobilfunk)
                }
                delay(3000)
            }
        }
    }

    fun stopRealtimeTaskUpdates() {
        realTimeJob?.cancel()
        realTimeJob = null
    }

    // ==========================================
    // SCHOOLS & AUTH
    // ==========================================

    suspend fun fetchSchools(): Result<List<SchoolInfoDto>> = runCatching {
        val response = client.get("$serverUrl/api/schools")
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<SchoolListResponseDto>(body).schools
        } else {
            error("Schulen konnten nicht geladen werden ($body)")
        }
    }

    suspend fun register(request: RegisterRequest): Result<AuthResponse> = runCatching {
        val response = client.post("$serverUrl/api/auth/register") {
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Created) {
            val auth = json.decodeFromString<AuthResponse>(body)
            if (!auth.token.isNullOrBlank()) {
                saveSession(auth.token, auth.user)
            }
            auth
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error("Registrierung fehlgeschlagen ($error)")
        }
    }

    suspend fun checkAccount(usernameOrEmail: String): Result<CheckAccountResponse> = runCatching {
        val response = client.post("$serverUrl/api/auth/check") {
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CheckAccountRequest(usernameOrEmail.trim())))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<CheckAccountResponse>(body)
        } else if (response.status == HttpStatusCode.NotFound) {
            val res = runCatching { json.decodeFromString<CheckAccountResponse>(body) }
                .getOrElse { CheckAccountResponse(exists = false, message = "Account nicht gefunden.") }
            res
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error("Überprüfung fehlgeschlagen ($error)")
        }
    }

    suspend fun login(request: LoginRequest): Result<AuthResponse> = runCatching {
        val response = client.post("$serverUrl/api/auth/login") {
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val auth = json.decodeFromString<AuthResponse>(body)
            if (auth.token != null && auth.user != null) {
                saveSession(auth.token, auth.user)
            }
            auth
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun setInitialPassword(request: SetInitialPasswordRequest): Result<AuthResponse> = runCatching {
        val response = client.post("$serverUrl/api/auth/set-initial-password") {
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val auth = json.decodeFromString<AuthResponse>(body)
            if (auth.token != null && auth.user != null) {
                saveSession(auth.token, auth.user)
            }
            auth
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun setup2Fa(): Result<TwoFactorSetupResponse> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.post("$serverUrl/api/auth/2fa/setup") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<TwoFactorSetupResponse>(body)
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun confirm2Fa(code: String): Result<Boolean> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.post("$serverUrl/api/auth/2fa/confirm") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(ConfirmTwoFactorRequest(code)))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            currentUser?.let { user ->
                val updated = user.copy(isTwoFactorEnabled = true)
                currentUser = updated
                PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(updated))
            }
            true
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun disable2Fa(): Result<Boolean> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.post("$serverUrl/api/auth/2fa/disable") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            currentUser?.let { user ->
                val updated = user.copy(isTwoFactorEnabled = false)
                currentUser = updated
                PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(updated))
            }
            true
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun verify2FaLogin(tempToken: String, code: String): Result<AuthResponse> = runCatching {
        val response = client.post("$serverUrl/api/auth/2fa/verify-login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(TwoFactorLoginRequest(tempToken = tempToken, code = code)))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val auth = json.decodeFromString<AuthResponse>(body)
            if (auth.token != null && auth.user != null) {
                saveSession(auth.token, auth.user)
            }
            auth
        } else {
            val error = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(error)
        }
    }

    suspend fun update2Fa(enabled: Boolean): Result<Boolean> = runCatching {
        if (enabled) {
            error("Bitte confirm2Fa() für die Einrichtung mit Authenticator-Code verwenden.")
        } else {
            disable2Fa().getOrThrow()
        }
    }

    suspend fun getProfile(): Result<UserProfileDto> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/auth/me") {
            header("Authorization", "Bearer $token")
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val user = json.decodeFromString<UserProfileDto>(body)
            currentUser = user
            PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(user))
            user
        } else {
            error("Profil konnte nicht geladen werden")
        }
    }

    suspend fun updateProfile(request: UpdateProfileRequest): Result<UserProfileDto> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.put("$serverUrl/api/auth/profile") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val user = json.decodeFromString<UserProfileDto>(body)
            currentUser = user
            PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(user))
            user
        } else {
            error("Profil-Update fehlgeschlagen")
        }
    }

    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): Result<UserProfileDto> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.post("$serverUrl/api/user/avatar") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance", clientInstanceId)
            contentType(ContentType.parse(mimeType))
            setBody(bytes)
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val user = json.decodeFromString<UserProfileDto>(body)
            currentUser = user
            PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(user))
            user
        } else {
            error("Avatar-Upload fehlgeschlagen: ${response.status}")
        }
    }

    suspend fun deleteAvatar(): Result<UserProfileDto> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.delete("$serverUrl/api/user/avatar") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance", clientInstanceId)
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val user = json.decodeFromString<UserProfileDto>(body)
            currentUser = user
            PlatformStorage.setString(KEY_CURRENT_USER, json.encodeToString(user))
            user
        } else {
            error("Avatar-Löschen fehlgeschlagen: ${response.status}")
        }
    }

    fun logout() {
        clearSession()
    }

    // ==========================================
    // KURSE & FÄCHER
    // ==========================================

    suspend fun fetchCourseCatalog(): Result<List<de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/user/courses/catalog") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem>>(body)
        } else {
            error("Kurskatalog konnte nicht geladen werden")
        }
    }

    suspend fun fetchUserCourses(): Result<List<de.kjltowinkler.msapp.data.courses.UserCourse>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/user/courses") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.courses.UserCourse>>(body)
        } else {
            error("Kurse konnten nicht geladen werden")
        }
    }

    suspend fun syncUserCourses(courses: List<de.kjltowinkler.msapp.data.courses.UserCourse>): Result<Boolean> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.put("$serverUrl/api/user/courses") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(courses))
        }
        response.status == HttpStatusCode.OK
    }

    // ==========================================
    // BENUTZEREINSTELLUNGEN
    // ==========================================

    suspend fun fetchUserSettings(): Result<de.kjltowinkler.msapp.data.settings.UserSettings> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/user/settings") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.settings.UserSettings>(body)
        } else {
            error("Einstellungen konnten nicht geladen werden: $body")
        }
    }

    suspend fun saveUserSettings(settings: de.kjltowinkler.msapp.data.settings.UserSettings): Result<Boolean> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.put("$serverUrl/api/user/settings") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance", clientInstanceId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(settings))
        }
        response.status == HttpStatusCode.OK
    }

    // ==========================================
    // AUFGABEN-SYNCHRONISATION
    // ==========================================

    suspend fun syncTasks(
        tasks: List<TaskItem>,
        lists: List<TaskList>,
        deletedTaskIds: List<String> = emptyList(),
        deletedListIds: List<String> = emptyList()
    ): Result<SyncTasksResponse> = runCatching {
        val token = authToken ?: error("Für die Synchronisation ist eine Anmeldung erforderlich.")
        val request = SyncTasksRequest(
            tasks = tasks,
            lists = lists,
            deletedTaskIds = deletedTaskIds,
            deletedListIds = deletedListIds
        )

        val response = client.post("$serverUrl/api/tasks/sync") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance-Id", clientInstanceId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<SyncTasksResponse>(body)
        } else {
            error("Aufgaben-Sync fehlgeschlagen: $body")
        }
    }

    suspend fun fetchTasks(): Result<List<TaskItem>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/tasks") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<TaskItem>>(body)
        } else {
            error("Aufgaben konnten nicht geladen werden")
        }
    }

    suspend fun fetchTaskLists(): Result<List<TaskList>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/tasks/lists") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<TaskList>>(body)
        } else {
            error("Listen konnten nicht geladen werden")
        }
    }

    // ==========================================
    // GETEILTE LISTEN (GOOGLE DOCS STYLE SHARING)
    // ==========================================

    suspend fun fetchShareInfo(listId: String): Result<de.kjltowinkler.msapp.data.task.SharedTaskListInfo> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/tasks/lists/$listId/share") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.task.SharedTaskListInfo>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun updateShareSettings(
        listId: String,
        request: de.kjltowinkler.msapp.data.task.UpdateShareSettingsRequest
    ): Result<de.kjltowinkler.msapp.data.task.SharedTaskListInfo> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.put("$serverUrl/api/tasks/lists/$listId/share") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.task.SharedTaskListInfo>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun searchUsers(query: String): Result<List<de.kjltowinkler.msapp.data.task.UserSearchResultDto>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/users/search") {
            header("Authorization", "Bearer $token")
            parameter("q", query.trim())
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.task.UserSearchResultDto>>(body)
        } else {
            emptyList()
        }
    }

    suspend fun getSuggestedUsers(): Result<List<de.kjltowinkler.msapp.data.task.UserSearchResultDto>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/users/suggestions") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.task.UserSearchResultDto>>(body)
        } else {
            emptyList()
        }
    }

    suspend fun fetchSharedListByToken(token: String): Result<de.kjltowinkler.msapp.data.task.SharedListDetailsDto> = runCatching {
        val reqToken = authToken
        val response = client.get("$serverUrl/api/tasks/share/$token") {
            if (!reqToken.isNullOrBlank()) {
                header("Authorization", "Bearer $reqToken")
            }
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.task.SharedListDetailsDto>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun joinSharedList(token: String): Result<de.kjltowinkler.msapp.data.task.SharedListJoinResponse> = runCatching {
        val reqToken = authToken ?: error("Für das Beitreten ist eine Anmeldung erforderlich.")
        val response = client.post("$serverUrl/api/tasks/share/$token/join") {
            header("Authorization", "Bearer $reqToken")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.task.SharedListJoinResponse>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun fetchPendingInvitations(): Result<List<de.kjltowinkler.msapp.data.task.SharedListInvitation>> = runCatching {
        val reqToken = authToken ?: error("Nicht angemeldet.")
        val response = client.get("$serverUrl/api/tasks/invitations") {
            header("Authorization", "Bearer $reqToken")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.task.SharedListInvitation>>(body)
        } else {
            error("Einladungen konnten nicht geladen werden: $body")
        }
    }

    suspend fun acceptInvitation(listId: String): Result<SimpleApiResponse> = runCatching {
        val reqToken = authToken ?: error("Nicht angemeldet.")
        val response = client.post("$serverUrl/api/tasks/invitations/$listId/accept") {
            header("Authorization", "Bearer $reqToken")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<SimpleApiResponse>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun declineInvitation(listId: String): Result<SimpleApiResponse> = runCatching {
        val reqToken = authToken ?: error("Nicht angemeldet.")
        val response = client.post("$serverUrl/api/tasks/invitations/$listId/decline") {
            header("Authorization", "Bearer $reqToken")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<SimpleApiResponse>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    suspend fun leaveSharedList(listId: String): Result<SimpleApiResponse> = runCatching {
        val reqToken = authToken ?: error("Nicht angemeldet.")
        val response = client.post("$serverUrl/api/tasks/lists/$listId/leave") {
            header("Authorization", "Bearer $reqToken")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<SimpleApiResponse>(body)
        } else {
            val err = runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body)
            error(err)
        }
    }

    var lastUpdatedFromServer: String? = null

    // ==========================================
    // STUNDENPLAN & VERTRETUNGSPLAN
    // ==========================================

    suspend fun fetchSubstitutions(className: String? = null, forceRefresh: Boolean = false): Result<List<SubstitutionEntry>> = runCatching {
        val params = mutableListOf<String>()
        if (!className.isNullOrBlank()) params.add("class=${className.trim()}")
        if (forceRefresh) params.add("forceRefresh=true")

        val queryString = if (params.isNotEmpty()) "?" + params.joinToString("&") else ""
        val url = "$serverUrl/api/substitutions$queryString"

        val response = client.get(url) {
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            val lastUpdated = response.headers["X-Last-Updated"]
            if (!lastUpdated.isNullOrBlank()) {
                lastUpdatedFromServer = lastUpdated
            }
            json.decodeFromString<List<SubstitutionEntry>>(body)
        } else {
            error("Vertretungsplan konnte nicht geladen werden: $body")
        }
    }

    suspend fun fetchTimetable(className: String = "09AR"): Result<ClassTimetableDto> = runCatching {
        val now = de.kjltowinkler.msapp.data.task.getCurrentEpochMillis()
        val response = client.get("$serverUrl/api/timetable?class=${className.trim()}&_t=$now") {
            header("X-School-Id", selectedSchoolId)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache, no-store, must-revalidate")
            header(io.ktor.http.HttpHeaders.Pragma, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<ClassTimetableDto>(body)
        } else {
            error("Stundenplan konnte nicht geladen werden: $body")
        }
    }

    suspend fun fetchTeacherDirectory(): Result<Map<String, de.kjltowinkler.msapp.data.timetable.TeacherInfo>> = runCatching {
        val now = de.kjltowinkler.msapp.data.task.getCurrentEpochMillis()
        val response = client.get("$serverUrl/api/timetable/teachers?_t=$now") {
            header("X-School-Id", selectedSchoolId)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache, no-store, must-revalidate")
            header(io.ktor.http.HttpHeaders.Pragma, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<Map<String, de.kjltowinkler.msapp.data.timetable.TeacherInfo>>(body)
        } else {
            error("Lehrerverzeichnis konnte nicht geladen werden: $body")
        }
    }

    // ==========================================
    // ADMIN ENDPOINTS
    // ==========================================

    suspend fun updateSubstitutionsAsAdmin(rawJsonOrEntries: String, adminKey: String): Result<AdminStatusResponse> = runCatching {
        val response = client.post("$serverUrl/api/admin/substitutions") {
            header("X-Admin-Key", adminKey)
            contentType(ContentType.Application.Json)
            setBody(rawJsonOrEntries)
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<AdminStatusResponse>(body)
        } else {
            error("Admin-Update fehlgeschlagen: $body")
        }
    }

    suspend fun updateTimetableAsAdmin(classTimetableJson: String, adminKey: String): Result<AdminStatusResponse> = runCatching {
        val response = client.post("$serverUrl/api/admin/timetable") {
            header("X-Admin-Key", adminKey)
            contentType(ContentType.Application.Json)
            setBody(classTimetableJson)
        }

        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<AdminStatusResponse>(body)
        } else {
            error("Admin-Stundenplan-Update fehlgeschlagen: $body")
        }
    }

    suspend fun fetchAppUpdateInfo(): Result<de.kjltowinkler.msapp.data.update.AppUpdateInfo> = runCatching {
        val response = client.get("$serverUrl/api/app/version?t=${de.kjltowinkler.msapp.data.task.getCurrentEpochMillis()}")
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.update.AppUpdateInfo>(body)
        } else {
            error("App-Update-Informationen konnten nicht abgerufen werden (HTTP ${response.status.value}): $body")
        }
    }

    // ==========================================
    // NEWS & EVENTS ENDPOINTS
    // ==========================================

    suspend fun getNews(): List<de.kjltowinkler.msapp.data.news.NewsItem> {
        val response = client.get("$serverUrl/api/news") {
            header("X-School-Id", selectedSchoolId)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            return json.decodeFromString<List<de.kjltowinkler.msapp.data.news.NewsItem>>(body)
        } else {
            error("Neuigkeiten konnten nicht geladen werden (HTTP ${response.status.value}): $body")
        }
    }

    suspend fun createNews(request: de.kjltowinkler.msapp.data.news.CreateNewsRequest, adminKey: String? = null): de.kjltowinkler.msapp.data.news.NewsItem {
        val response = client.post("$serverUrl/api/admin/news") {
            if (adminKey != null) {
                header("X-Admin-Key", adminKey)
            } else if (authToken != null) {
                header(io.ktor.http.HttpHeaders.Authorization, "Bearer $authToken")
            }
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Created || response.status == HttpStatusCode.OK) {
            return json.decodeFromString<de.kjltowinkler.msapp.data.news.NewsItem>(body)
        } else {
            error("Neuigkeit konnte nicht erstellt werden: $body")
        }
    }

    suspend fun deleteNews(id: String, adminKey: String? = null): Boolean {
        val response = client.delete("$serverUrl/api/admin/news/$id") {
            if (adminKey != null) {
                header("X-Admin-Key", adminKey)
            } else if (authToken != null) {
                header(io.ktor.http.HttpHeaders.Authorization, "Bearer $authToken")
            }
            header("X-School-Id", selectedSchoolId)
        }
        return response.status == HttpStatusCode.OK
    }

    suspend fun updateNews(item: de.kjltowinkler.msapp.data.news.NewsItem, adminKey: String? = null): Result<SimpleApiResponse> = runCatching {
        val response = client.put("$serverUrl/api/admin/news/${item.id}") {
            if (adminKey != null) {
                header("X-Admin-Key", adminKey)
            } else if (authToken != null) {
                header(io.ktor.http.HttpHeaders.Authorization, "Bearer $authToken")
            }
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(item))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    // ==========================================
    // RMV / SCHULWEG TRANSIT ENDPOINTS
    // ==========================================

    suspend fun searchTransitStops(
        query: String,
        lat: Double? = null,
        lon: Double? = null
    ): Result<de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse> = runCatching {
        val response = client.get("$serverUrl/api/transit/stops") {
            parameter("q", query)
            if (lat != null) parameter("lat", lat)
            if (lon != null) parameter("lon", lon)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse>(body)
        } else {
            error("Haltestellensuche fehlgeschlagen (HTTP ${response.status.value}): $body")
        }
    }

    suspend fun getNearbyTransitStops(
        lat: Double,
        lon: Double,
        radius: Int = 2000
    ): Result<de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse> = runCatching {
        val response = client.get("$serverUrl/api/transit/nearby") {
            parameter("lat", lat)
            parameter("lon", lon)
            parameter("radius", radius)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.schoolway.RmvStopSearchResponse>(body)
        } else {
            error("Nahe Haltestellen konnten nicht geladen werden (HTTP ${response.status.value}): $body")
        }
    }

    suspend fun getTransitDepartures(
        stopId: String = "",
        stopName: String,
        destStopId: String = "",
        destName: String = "",
        line: String = "",
        duration: Int = 90,
        date: String = "",
        time: String = "",
        searchForArrival: Boolean = false
    ): Result<de.kjltowinkler.msapp.data.schoolway.RmvDeparturesResponse> = runCatching {
        val response = client.get("$serverUrl/api/transit/departures") {
            if (stopId.isNotBlank()) parameter("stopId", stopId)
            parameter("stopName", stopName)
            if (destStopId.isNotBlank()) parameter("destStopId", destStopId)
            if (destName.isNotBlank()) parameter("destName", destName)
            if (line.isNotBlank()) parameter("line", line)
            parameter("duration", duration)
            if (date.isNotBlank()) parameter("date", date)
            if (time.isNotBlank()) parameter("time", time)
            if (searchForArrival) parameter("searchForArrival", true)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.schoolway.RmvDeparturesResponse>(body)
        } else {
            error("RMV-Abfahrten konnten nicht geladen werden (HTTP ${response.status.value}): $body")
        }
    }

    suspend fun getTransitRoute(
        startStopId: String = "",
        startStopName: String,
        endStopId: String = "",
        endStopName: String,
        line: String = ""
    ): Result<de.kjltowinkler.msapp.data.schoolway.RmvBusRouteResponse> = runCatching {
        val response = client.get("$serverUrl/api/transit/route") {
            if (startStopId.isNotBlank()) parameter("startStopId", startStopId)
            parameter("startStopName", startStopName)
            if (endStopId.isNotBlank()) parameter("endStopId", endStopId)
            parameter("endStopName", endStopName)
            if (line.isNotBlank()) parameter("line", line)
            header(io.ktor.http.HttpHeaders.CacheControl, "no-cache")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.schoolway.RmvBusRouteResponse>(body)
        } else {
            error("RMV-Route konnte nicht geladen werden (HTTP ${response.status.value}): $body")
        }
    }

    // ==========================================
    // KLAUSURTERMINE-SYNCHRONISATION
    // ==========================================

    suspend fun fetchExams(): Result<List<de.kjltowinkler.msapp.data.exam.ExamItem>> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.get("$serverUrl/api/exams") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<List<de.kjltowinkler.msapp.data.exam.ExamItem>>(body)
        } else {
            error("Klausurtermine konnten nicht geladen werden: $body")
        }
    }

    suspend fun syncExams(
        exams: List<de.kjltowinkler.msapp.data.exam.ExamItem>,
        deletedExamIds: List<String> = emptyList()
    ): Result<de.kjltowinkler.msapp.data.exam.SyncExamsResponse> = runCatching {
        val token = authToken ?: error("Für die Synchronisation ist eine Anmeldung erforderlich.")
        val request = de.kjltowinkler.msapp.data.exam.SyncExamsRequest(
            exams = exams,
            deletedExamIds = deletedExamIds
        )
        val response = client.post("$serverUrl/api/exams/sync") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance-Id", clientInstanceId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(request))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.exam.SyncExamsResponse>(body)
        } else {
            error("Klausuren-Sync fehlgeschlagen: $body")
        }
    }

    suspend fun upsertClassExam(
        exam: de.kjltowinkler.msapp.data.exam.SchoolExamItem
    ): Result<de.kjltowinkler.msapp.data.exam.SchoolExamItem> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.post("$serverUrl/api/exams/class") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance-Id", clientInstanceId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(exam))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Created || response.status == HttpStatusCode.OK) {
            json.decodeFromString<de.kjltowinkler.msapp.data.exam.SchoolExamItem>(body)
        } else {
            error("Klassenarbeit konnte nicht gespeichert werden: $body")
        }
    }

    suspend fun deleteClassExam(examId: String): Result<Boolean> = runCatching {
        val token = authToken ?: error("Nicht angemeldet")
        val response = client.delete("$serverUrl/api/exams/class/$examId") {
            header("Authorization", "Bearer $token")
            header("X-Client-Instance-Id", clientInstanceId)
        }
        response.status == HttpStatusCode.OK
    }

    // ==========================================
    // ADMIN PANEL API ENDPOINTS (IN-APP)
    // ==========================================

    @kotlinx.serialization.Serializable
    data class AdminCreateUserDto(
        val username: String,
        val email: String,
        val password: String = "",
        val fullName: String = "",
        val className: String = "9aR",
        val schoolType: String = "Realschule",
        val classTeacher: String = "Hr. Thomas",
        val studentId: String = "",
        val role: String = "USER"
    )

    @kotlinx.serialization.Serializable
    data class AdminResetPasswordDto(val newPassword: String = "")

    @kotlinx.serialization.Serializable
    data class AdminServerStatsDto(
        val status: String = "ONLINE",
        val totalUsers: Int = 0,
        val totalTasks: Int = 0,
        val totalSubstitutions: Int = 0,
        val substitutionsLastUpdated: Long = 0L,
        val uptimeMillis: Long = 0L,
        val freeMemoryMb: Long = 0L,
        val totalMemoryMb: Long = 0L
    )

    @kotlinx.serialization.Serializable
    data class AdminSchulportalStatusDto(
        val hasCredentials: Boolean = false,
        val schoolId: String = "",
        val username: String = "",
        val autoSyncEnabled: Boolean = true,
        val syncIntervalMinutes: Int = 15,
        val lastSyncTimestamp: Long = 0L,
        val lastSyncText: String = "",
        val lastStatusMessage: String = "",
        val entriesCount: Int = 0
    )

    @kotlinx.serialization.Serializable
    data class AdminSchulportalCredentialsDto(
        val schoolId: String = "4322",
        val username: String,
        val password: String,
        val autoSyncEnabled: Boolean = true,
        val syncIntervalMinutes: Int = 15
    )

    @kotlinx.serialization.Serializable
    data class AdminCreateSchoolDto(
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

    private fun requireAdminToken(): String = authToken ?: error("Admin-Anmeldung erforderlich.")

    suspend fun adminFetchUsers(): Result<List<UserProfileDto>> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/users") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Fehler beim Laden der Benutzer: $body")
    }

    suspend fun adminCreateUser(req: AdminCreateUserDto): Result<UserProfileDto> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/users") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(req))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Created || response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminDeleteUser(userId: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/users/$userId") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminResetPassword(userId: String, newPassword: String = ""): Result<UserProfileDto> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/users/$userId/password") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(AdminResetPasswordDto(newPassword)))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminReset2Fa(userId: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/users/$userId/reset-2fa") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminFetchStats(): Result<AdminServerStatsDto> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/stats") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Statistiken konnten nicht geladen werden: $body")
    }

    suspend fun adminFetchSchulportalStatus(): Result<AdminSchulportalStatusDto> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/schulportal/status") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Schulportal-Status konnte nicht geladen werden: $body")
    }

    suspend fun adminSaveSchulportalCredentials(req: AdminSchulportalCredentialsDto): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/schulportal/credentials") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(req))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminTriggerSchulportalSync(): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/schulportal/sync") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminFetchTimetableClasses(): Result<List<String>> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/timetable/classes") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Klassen konnten nicht geladen werden: $body")
    }

    suspend fun adminDeleteTimetableClass(className: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/timetable/${className.encodeURLParameter()}") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(body)
    }

    suspend fun adminFetchSchoolTasks(): Result<List<de.kjltowinkler.msapp.data.task.SchoolTaskItem>> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/school-tasks") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Schulaufgaben konnten nicht geladen werden: $body")
    }

    suspend fun adminSaveSchoolTask(task: de.kjltowinkler.msapp.data.task.SchoolTaskItem): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/school-tasks") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(task))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminDeleteSchoolTask(id: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/school-tasks/$id") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(body)
    }

    suspend fun adminFetchSchoolExams(): Result<List<de.kjltowinkler.msapp.data.exam.SchoolExamItem>> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/school-exams") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Schulklausuren konnten nicht geladen werden: $body")
    }

    suspend fun adminSaveSchoolExam(exam: de.kjltowinkler.msapp.data.exam.SchoolExamItem): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/school-exams") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(exam))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK || response.status == HttpStatusCode.Created) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminDeleteSchoolExam(id: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/school-exams/$id") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(body)
    }

    suspend fun adminFetchCourses(): Result<List<de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem>> = runCatching {
        val token = requireAdminToken()
        val response = client.get("$serverUrl/api/admin/courses") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error("Kurse konnten nicht geladen werden: $body")
    }

    suspend fun adminSaveCourse(course: de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem): Result<de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/courses") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(course))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminDeleteCourse(id: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/courses/$id") {
            header("Authorization", "Bearer $token")
            header("X-School-Id", selectedSchoolId)
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(body)
    }

    suspend fun adminCreateSchool(req: AdminCreateSchoolDto): Result<SchoolInfoDto> = runCatching {
        val token = requireAdminToken()
        val response = client.post("$serverUrl/api/admin/schools") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(req))
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Created || response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }

    suspend fun adminDeleteSchool(id: String): Result<SimpleApiResponse> = runCatching {
        val token = requireAdminToken()
        val response = client.delete("$serverUrl/api/admin/schools/${id.encodeURLParameter()}") {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.OK) json.decodeFromString(body)
        else error(runCatching { json.decodeFromString<SimpleApiResponse>(body).message }.getOrDefault(body))
    }
}
