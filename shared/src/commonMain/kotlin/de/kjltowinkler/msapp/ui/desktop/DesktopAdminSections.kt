package de.kjltowinkler.msapp.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.auth.UserProfileDto
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.backend.SchoolInfoDto
import de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem
import de.kjltowinkler.msapp.data.exam.SchoolExamItem
import de.kjltowinkler.msapp.data.news.CreateNewsRequest
import de.kjltowinkler.msapp.data.news.NewsItem
import de.kjltowinkler.msapp.data.news.NewsRepository
import de.kjltowinkler.msapp.data.news.NewsType
import de.kjltowinkler.msapp.data.task.SchoolTaskItem
import de.kjltowinkler.msapp.util.PlatformAppUpdater
import kotlinx.coroutines.launch

@Composable
fun AdminUsersSection() {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<UserProfileDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var generatedPasswordBanner by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchUsers()
                .onSuccess {
                    users = it
                    isError = false
                }
                .onFailure {
                    statusMsg = it.message ?: "Benutzer konnten nicht geladen werden"
                    isError = true
                }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    val filtered = remember(users, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) users
        else users.filter {
            it.username.lowercase().contains(q) ||
                it.fullName.lowercase().contains(q) ||
                it.email.lowercase().contains(q) ||
                it.className.lowercase().contains(q)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AdminActionHeader(
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            searchPlaceholder = "Benutzer suchen...",
            primaryLabel = "Benutzer anlegen",
            onPrimaryClick = { showCreateDialog = true },
            onRefresh = { reload() }
        )

        generatedPasswordBanner?.let { pwInfo ->
            AdminBanner(text = pwInfo, isError = false, onDismiss = { generatedPasswordBanner = null })
        }
        statusMsg?.let { msg ->
            AdminBanner(text = msg, isError = isError, onDismiss = { statusMsg = null })
        }

        if (isLoading) {
            AdminLoadingBox()
        } else if (filtered.isEmpty()) {
            AdminEmptyBox("Keine Benutzer gefunden.")
        } else {
            filtered.forEach { user ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.fullName.ifBlank { user.username },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "@${user.username} • ${user.className} • ${user.role}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                                )
                                Text(
                                    text = user.email,
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                                )
                            }
                            if (user.isTwoFactorEnabled) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                    Text(
                                        text = "2FA",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        BackendApiClient.adminResetPassword(user.id)
                                            .onSuccess { updated ->
                                                val pw = updated.initialPassword ?: "zurückgesetzt"
                                                generatedPasswordBanner = "Neues Initialpasswort für @${user.username}: $pw"
                                                reload()
                                            }
                                            .onFailure {
                                                statusMsg = it.message
                                                isError = true
                                            }
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Passwort Reset", maxLines = 1, fontSize = 12.sp)
                            }

                            if (user.isTwoFactorEnabled) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            BackendApiClient.adminReset2Fa(user.id)
                                                .onSuccess {
                                                    statusMsg = "2FA für @${user.username} zurückgesetzt."
                                                    isError = false
                                                    reload()
                                                }
                                                .onFailure {
                                                    statusMsg = it.message
                                                    isError = true
                                                }
                                        }
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("2FA Reset", maxLines = 1, fontSize = 12.sp)
                                }
                            }

                            IconButton(
                                onClick = {
                                    scope.launch {
                                        BackendApiClient.adminDeleteUser(user.id)
                                            .onSuccess {
                                                statusMsg = "Benutzer @${user.username} gelöscht."
                                                isError = false
                                                reload()
                                            }
                                            .onFailure {
                                                statusMsg = it.message
                                                isError = true
                                            }
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Löschen", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var username by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var fullName by remember { mutableStateOf("") }
        var className by remember { mutableStateOf("9aR") }
        var role by remember { mutableStateOf("USER") }
        var password by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Benutzer anlegen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Benutzername*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("E-Mail*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Voller Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = className, onValueChange = { className = it }, label = { Text("Klasse (z. B. 9aR)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Rolle (USER / TEACHER / ADMIN)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Passwort (leer = Initialpasswort)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = username.isNotBlank() && email.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminCreateUser(
                                BackendApiClient.AdminCreateUserDto(
                                    username = username.trim(),
                                    email = email.trim(),
                                    password = password.trim(),
                                    fullName = fullName.trim(),
                                    className = className.trim().ifBlank { "9aR" },
                                    role = role.trim().uppercase().ifBlank { "USER" }
                                )
                            ).onSuccess { created ->
                                showCreateDialog = false
                                val pw = created.initialPassword
                                generatedPasswordBanner = if (!pw.isNullOrBlank()) {
                                    "Benutzer @${created.username} erstellt • Initialpasswort: $pw"
                                } else {
                                    "Benutzer @${created.username} erstellt."
                                }
                                reload()
                            }.onFailure {
                                statusMsg = it.message
                                isError = true
                                showCreateDialog = false
                            }
                        }
                    }
                ) { Text("Erstellen") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
fun AdminSystemSection() {
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<BackendApiClient.AdminServerStatsDto?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchStats()
                .onSuccess {
                    stats = it
                    errorMsg = null
                }
                .onFailure { errorMsg = it.message }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = { reload() }, shape = CircleShape) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Aktualisieren")
            }
        }
        errorMsg?.let { AdminBanner(text = it, isError = true, onDismiss = { errorMsg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else {
            val s = stats
            AdminKeyValueCard(
                title = "Server-Statistiken",
                rows = if (s != null) {
                    listOf(
                        "Status" to s.status,
                        "Benutzer gesamt" to s.totalUsers.toString(),
                        "Aufgaben gesamt" to s.totalTasks.toString(),
                        "Vertretungen" to s.totalSubstitutions.toString(),
                        "RAM (frei / gesamt)" to "${s.freeMemoryMb} MB / ${s.totalMemoryMb} MB",
                        "App-Version" to "${PlatformAppUpdater.currentVersionName} (Build ${PlatformAppUpdater.currentVersionCode})"
                    )
                } else {
                    listOf("Status" to "Keine Serverdaten verfügbar")
                }
            )
        }
    }
}

@Composable
fun AdminSchulportalSection() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<BackendApiClient.AdminSchulportalStatusDto?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isSyncing by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCredsDialog by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchSchulportalStatus()
                .onSuccess { status = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        isSyncing = true
                        BackendApiClient.adminTriggerSchulportalSync()
                            .onSuccess { res -> msg = res.message; isError = false; reload() }
                            .onFailure { msg = it.message; isError = true }
                        isSyncing = false
                    }
                },
                enabled = !isSyncing,
                shape = CircleShape,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isSyncing) "Synchronisiere..." else "Jetzt synchronisieren", maxLines = 1)
            }
            FilledTonalButton(
                onClick = { showCredsDialog = true },
                shape = CircleShape,
                modifier = Modifier.weight(1f)
            ) {
                Text("Zugangsdaten", maxLines = 1)
            }
        }

        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }

        if (isLoading) {
            AdminLoadingBox()
        } else {
            val st = status
            AdminKeyValueCard(
                title = "Schulportal-Status",
                rows = if (st != null) {
                    listOf(
                        "Zugangsdaten hinterlegt" to if (st.hasCredentials) "Ja (${st.username})" else "Nein",
                        "Schul-ID (SPH)" to st.schoolId.ifBlank { "—" },
                        "Auto-Sync" to if (st.autoSyncEnabled) "Aktiv (${st.syncIntervalMinutes} Min.)" else "Aus",
                        "Letzter Sync" to st.lastSyncText.ifBlank { "—" },
                        "Geladene Einträge" to st.entriesCount.toString(),
                        "Letzte Meldung" to st.lastStatusMessage.ifBlank { "—" }
                    )
                } else {
                    listOf("Status" to "Nicht geladen")
                }
            )
        }
    }

    if (showCredsDialog) {
        var sphId by remember { mutableStateOf(status?.schoolId?.ifBlank { "4322" } ?: "4322") }
        var user by remember { mutableStateOf(status?.username.orEmpty()) }
        var pass by remember { mutableStateOf("") }
        var autoSync by remember { mutableStateOf(status?.autoSyncEnabled ?: true) }

        AlertDialog(
            onDismissRequest = { showCredsDialog = false },
            title = { Text("Schulportal-Zugangsdaten") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sphId, onValueChange = { sphId = it }, label = { Text("SPH Schul-ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Benutzername*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Passwort*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = autoSync, onCheckedChange = { autoSync = it })
                        Text("Automatischer Sync alle 15 Min.")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = user.isNotBlank() && pass.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminSaveSchulportalCredentials(
                                BackendApiClient.AdminSchulportalCredentialsDto(
                                    schoolId = sphId.trim().ifBlank { "4322" },
                                    username = user.trim(),
                                    password = pass,
                                    autoSyncEnabled = autoSync
                                )
                            ).onSuccess { res ->
                                msg = res.message
                                isError = false
                                showCredsDialog = false
                                reload()
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCredsDialog = false
                            }
                        }
                    }
                ) { Text("Speichern") }
            },
            dismissButton = {
                TextButton(onClick = { showCredsDialog = false }) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
fun AdminTimetableSection() {
    val scope = rememberCoroutineScope()
    var classes by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchTimetableClasses()
                .onSuccess { classes = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FilledTonalButton(onClick = { reload() }, shape = CircleShape) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else if (classes.isEmpty()) {
            AdminEmptyBox("Keine Klassen-Stundenpläne hinterlegt.")
        } else {
            classes.forEach { cls ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Klasse $cls",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                scope.launch {
                                    BackendApiClient.adminDeleteTimetableClass(cls)
                                        .onSuccess { msg = "Stundenplan für $cls gelöscht."; isError = false; reload() }
                                        .onFailure { msg = it.message; isError = true }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Löschen", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminSchoolTasksSection() {
    val scope = rememberCoroutineScope()
    var tasks by remember { mutableStateOf<List<SchoolTaskItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchSchoolTasks()
                .onSuccess { tasks = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showCreate = true }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Text("Neue Schulaufgabe")
            }
            FilledTonalIconButton(onClick = { reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else if (tasks.isEmpty()) {
            AdminEmptyBox("Keine globalen Schulaufgaben vorhanden.")
        } else {
            tasks.forEach { task ->
                AdminSimpleDeleteCard(
                    title = task.title,
                    subtitle = "${task.subject.ifBlank { "Allgemein" }} • Klasse ${task.targetClass} • ${task.deadlineDate.ifBlank { task.dueDate }}",
                    onDelete = {
                        scope.launch {
                            BackendApiClient.adminDeleteSchoolTask(task.id)
                                .onSuccess { msg = "Schulaufgabe gelöscht."; isError = false; reload() }
                                .onFailure { msg = it.message; isError = true }
                        }
                    }
                )
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var subject by remember { mutableStateOf("") }
        var targetClass by remember { mutableStateOf("09AR") }
        var dueDate by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Schulaufgabe erstellen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Titel*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Fach") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = targetClass, onValueChange = { targetClass = it }, label = { Text("Klasse (z. B. 09AR)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("Fällig am (z. B. 2026-12-20)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Beschreibung") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminSaveSchoolTask(
                                SchoolTaskItem(
                                    title = title.trim(),
                                    subject = subject.trim(),
                                    targetClass = targetClass.trim().ifBlank { "09AR" },
                                    dueDate = dueDate.trim(),
                                    deadlineDate = dueDate.trim(),
                                    description = desc.trim()
                                )
                            ).onSuccess { res ->
                                msg = res.message
                                isError = false
                                showCreate = false
                                reload()
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCreate = false
                            }
                        }
                    }
                ) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
fun AdminSchoolExamsSection() {
    val scope = rememberCoroutineScope()
    var exams by remember { mutableStateOf<List<SchoolExamItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchSchoolExams()
                .onSuccess { exams = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showCreate = true }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Text("Neue Schulklausur")
            }
            FilledTonalIconButton(onClick = { reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else if (exams.isEmpty()) {
            AdminEmptyBox("Keine Schulklausuren vorhanden.")
        } else {
            exams.forEach { exam ->
                AdminSimpleDeleteCard(
                    title = "${exam.subject}: ${exam.title}",
                    subtitle = "Klasse ${exam.targetClass} • ${exam.date} ${exam.time} • Raum ${exam.room.ifBlank { "—" }}",
                    onDelete = {
                        scope.launch {
                            BackendApiClient.adminDeleteSchoolExam(exam.id)
                                .onSuccess { msg = "Schulklausur gelöscht."; isError = false; reload() }
                                .onFailure { msg = it.message; isError = true }
                        }
                    }
                )
            }
        }
    }

    if (showCreate) {
        var subject by remember { mutableStateOf("") }
        var title by remember { mutableStateOf("") }
        var targetClass by remember { mutableStateOf("09AR") }
        var date by remember { mutableStateOf("") }
        var time by remember { mutableStateOf("08:00") }
        var room by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Schulklausur erstellen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Fach*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Thema / Titel*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = targetClass, onValueChange = { targetClass = it }, label = { Text("Klasse (z. B. 09AR)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Datum (YYYY-MM-DD)*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = time, onValueChange = { time = it }, label = { Text("Uhrzeit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Raum") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = subject.isNotBlank() && title.isNotBlank() && date.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminSaveSchoolExam(
                                SchoolExamItem(
                                    subject = subject.trim(),
                                    title = title.trim(),
                                    targetClass = targetClass.trim().ifBlank { "09AR" },
                                    date = date.trim(),
                                    time = time.trim(),
                                    room = room.trim()
                                )
                            ).onSuccess { res ->
                                msg = res.message
                                isError = false
                                showCreate = false
                                reload()
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCreate = false
                            }
                        }
                    }
                ) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
fun AdminNewsSection() {
    val scope = rememberCoroutineScope()
    val newsList by NewsRepository.newsFlow.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showCreate = true }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Text("Neue Neuigkeit")
            }
            FilledTonalIconButton(onClick = { scope.launch { NewsRepository.loadNews(forceRefresh = true) } }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (newsList.isEmpty()) {
            AdminEmptyBox("Keine Neuigkeiten vorhanden.")
        } else {
            newsList.forEach { item ->
                AdminSimpleDeleteCard(
                    title = item.title,
                    subtitle = "${item.type.name} • ${item.dateText.ifBlank { item.author }}",
                    onDelete = {
                        scope.launch {
                            runCatching { BackendApiClient.deleteNews(item.id) }
                                .onSuccess { deleted ->
                                    if (deleted) {
                                        msg = "Neuigkeit gelöscht."
                                        isError = false
                                        NewsRepository.loadNews(forceRefresh = true)
                                    }
                                }
                                .onFailure { msg = it.message; isError = true }
                        }
                    }
                )
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var dateText by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Neuigkeit veröffentlichen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Titel*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dateText, onValueChange = { dateText = it }, label = { Text("Datumstext (z. B. 18.12.2026)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Beschreibung*") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && desc.isNotBlank(),
                    onClick = {
                        scope.launch {
                            runCatching {
                                BackendApiClient.createNews(
                                    CreateNewsRequest(
                                        title = title.trim(),
                                        description = desc.trim(),
                                        type = NewsType.NEWS,
                                        dateText = dateText.trim()
                                    )
                                )
                            }.onSuccess {
                                msg = "Neuigkeit veröffentlicht."
                                isError = false
                                showCreate = false
                                NewsRepository.loadNews(forceRefresh = true)
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCreate = false
                            }
                        }
                    }
                ) { Text("Veröffentlichen") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
fun AdminCoursesSection() {
    val scope = rememberCoroutineScope()
    var courses by remember { mutableStateOf<List<SchoolCourseCatalogItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.adminFetchCourses()
                .onSuccess { courses = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(BackendApiClient.selectedSchoolId) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showCreate = true }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Text("Neuer Kurs")
            }
            FilledTonalIconButton(onClick = { reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else if (courses.isEmpty()) {
            AdminEmptyBox("Keine Kurse im Schulkatalog vorhanden.")
        } else {
            courses.forEach { c ->
                AdminSimpleDeleteCard(
                    title = c.name.ifBlank { c.subject },
                    subtitle = "${c.subject} • ${c.category} • Lehrkraft: ${c.teacher.ifBlank { "—" }}",
                    onDelete = {
                        scope.launch {
                            BackendApiClient.adminDeleteCourse(c.id)
                                .onSuccess { msg = "Kurs gelöscht."; isError = false; reload() }
                                .onFailure { msg = it.message; isError = true }
                        }
                    }
                )
            }
        }
    }

    if (showCreate) {
        var subject by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        var teacher by remember { mutableStateOf("") }
        var room by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("WPU") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Kurs hinzufügen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Fach*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Kursname") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("Lehrkraft") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("Raum") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Kategorie (WPU / AG / ...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = subject.isNotBlank() || name.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminSaveCourse(
                                SchoolCourseCatalogItem(
                                    subject = subject.trim(),
                                    name = name.trim(),
                                    teacher = teacher.trim(),
                                    room = room.trim(),
                                    category = category.trim().ifBlank { "WPU" }
                                )
                            ).onSuccess {
                                msg = "Kurs gespeichert."
                                isError = false
                                showCreate = false
                                reload()
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCreate = false
                            }
                        }
                    }
                ) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
fun AdminSchoolsSection() {
    val scope = rememberCoroutineScope()
    var schools by remember { mutableStateOf<List<SchoolInfoDto>>(emptyList()) }
    var activeSchoolId by remember { mutableStateOf(BackendApiClient.selectedSchoolId) }
    var isLoading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            isLoading = true
            BackendApiClient.fetchSchools()
                .onSuccess { schools = it; isError = false }
                .onFailure { msg = it.message; isError = true }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showCreate = true }, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Text("Neue Schule")
            }
            FilledTonalIconButton(onClick = { reload() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
        msg?.let { AdminBanner(text = it, isError = isError, onDismiss = { msg = null }) }
        if (isLoading) {
            AdminLoadingBox()
        } else if (schools.isEmpty()) {
            AdminEmptyBox("Keine Schulen gefunden.")
        } else {
            schools.forEach { school ->
                val isSelected = school.id == activeSchoolId
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = school.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "ID: ${school.id} • ${school.city.ifBlank { "—" }}",
                                style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                        if (!isSelected) {
                            FilledTonalButton(
                                onClick = {
                                    BackendApiClient.selectSchool(school.id)
                                    activeSchoolId = school.id
                                    msg = "Aktive Schule auf ${school.name} gewechselt."
                                    isError = false
                                },
                                shape = CircleShape
                            ) {
                                Text("Auswählen")
                            }
                        } else {
                            Text(
                                text = "Aktiv",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var shortName by remember { mutableStateOf("") }
        var city by remember { mutableStateOf("") }
        var sphId by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Neue Schule anlegen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Schulname*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = shortName, onValueChange = { shortName = it }, label = { Text("Kürzel") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("Stadt / Ort") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sphId, onValueChange = { sphId = it }, label = { Text("Schulportal-ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        scope.launch {
                            BackendApiClient.adminCreateSchool(
                                BackendApiClient.AdminCreateSchoolDto(
                                    name = name.trim(),
                                    shortName = shortName.trim(),
                                    city = city.trim(),
                                    schulportalId = sphId.trim()
                                )
                            ).onSuccess { created ->
                                msg = "Schule '${created.name}' angelegt."
                                isError = false
                                showCreate = false
                                reload()
                            }.onFailure {
                                msg = it.message
                                isError = true
                                showCreate = false
                            }
                        }
                    }
                ) { Text("Erstellen") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun AdminActionHeader(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    searchPlaceholder: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    onRefresh: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text(searchPlaceholder) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPrimaryClick, shape = CircleShape, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(primaryLabel, maxLines = 1)
            }
            FilledTonalIconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren")
            }
        }
    }
}

@Composable
private fun AdminBanner(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Schließen", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun AdminLoadingBox() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun AdminEmptyBox(text: String) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            modifier = Modifier.padding(20.dp)
        )
    }
}

@Composable
private fun AdminSimpleDeleteCard(
    title: String,
    subtitle: String,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Löschen", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun AdminKeyValueCard(
    title: String,
    rows: List<Pair<String, String>>
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            )
            rows.forEachIndexed { index, (label, value) ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
                if (index < rows.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}
