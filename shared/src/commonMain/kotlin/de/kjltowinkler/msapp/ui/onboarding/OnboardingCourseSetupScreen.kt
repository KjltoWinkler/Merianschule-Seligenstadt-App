package de.kjltowinkler.msapp.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.courses.CourseRepository
import de.kjltowinkler.msapp.data.courses.SchoolCourseCatalogItem
import de.kjltowinkler.msapp.data.courses.UserCourse
import de.kjltowinkler.msapp.data.settings.SettingsRepository
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Mehrstufiger Setup-Assistent zur Kurseinrichtung (WPU, A/B-Woche, Ethik/Religion, 2. Fremdsprache).
 * Wird beim Einrichten der App angezeigt, wenn [SettingsRepository.settings.coursesSetupCompleted] false ist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingCourseSetupScreen(
    userClassName: String = "9aR",
    onBackClicked: () -> Unit = {},
    onCompleted: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    var currentStep by remember { mutableIntStateOf(0) } // 0 = WPU & Rhythmus, 1 = Religion/Sprache, 2 = Übersicht
    var isLoadingCatalog by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    val catalog = remember { mutableStateListOf<SchoolCourseCatalogItem>() }
    val selectedCourseIds = remember { mutableStateListOf<String>() }

    // Fallback-Auswahl, falls im Admin-Panel noch kein Katalog für die Kategorie angelegt wurde
    var fallbackWpuName by remember { mutableStateOf("") }
    var fallbackWpuTeacher by remember { mutableStateOf("") }
    var fallbackWpuParity by remember { mutableStateOf("ALL") }
    var fallbackWpuGroup by remember { mutableStateOf("") }
    var fallbackRelEth by remember { mutableStateOf("") }
    var fallbackLang by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        isLoadingCatalog = true
        val remoteCatalog = BackendApiClient.fetchCourseCatalog().getOrNull().orEmpty()
        catalog.clear()
        catalog.addAll(remoteCatalog)
        CourseRepository.setCatalog(remoteCatalog)

        val remoteUserCourses = BackendApiClient.fetchUserCourses().getOrNull()
            ?: CourseRepository.courses.toList()

        selectedCourseIds.clear()
        remoteUserCourses.forEach { uc ->
            val matchId = uc.catalogCourseId.ifBlank { uc.id }
            if (remoteCatalog.any { it.id == matchId } && matchId !in selectedCourseIds) {
                selectedCourseIds.add(matchId)
            }
        }

        // Bestehende Fallback-Werte vorbefüllen
        remoteUserCourses.firstOrNull {
            it.subject.contains("WPU", true) || it.category.equals("WPU", true)
        }?.let { wpu ->
            fallbackWpuName = wpu.name
            fallbackWpuTeacher = wpu.teacher
            fallbackWpuParity = wpu.weekParity.ifBlank { "ALL" }
            fallbackWpuGroup = wpu.groupLabel
        }
        remoteUserCourses.firstOrNull {
            it.subject.contains("Ethik", true) || it.subject.contains("Religion", true)
        }?.let { rel ->
            fallbackRelEth = rel.subject
        }
        remoteUserCourses.firstOrNull {
            it.subject.equals("Französisch", true) ||
                it.subject.equals("Latein", true) ||
                it.subject.equals("Spanisch", true)
        }?.let { lang ->
            fallbackLang = lang.subject
        }
        isLoadingCatalog = false
    }

    val wpuCatalog = catalog.filter {
        it.category.equals("WPU", ignoreCase = true) || it.subject.contains("WPU", ignoreCase = true)
    }
    val relLangCatalog = catalog.filter {
        it.category.equals("RELIGION_ETHIK", ignoreCase = true) ||
            it.category.equals("LANGUAGE", ignoreCase = true) ||
            it.subject.contains("Ethik", ignoreCase = true) ||
            it.subject.contains("Religion", ignoreCase = true) ||
            it.subject.equals("Französisch", ignoreCase = true) ||
            it.subject.equals("Latein", ignoreCase = true) ||
            it.subject.equals("Spanisch", ignoreCase = true)
    }

    fun buildFinalCourses(): List<UserCourse> {
        val result = mutableListOf<UserCourse>()
        // 1. Ausgewählte Katalog-Kurse übernehmen (inkl. Zeitpläne & A/B-Woche)
        for (id in selectedCourseIds) {
            catalog.firstOrNull { it.id == id }?.let { item ->
                result.add(item.toUserCourse())
            }
        }
        // 2. Fallback-WPU ergänzen, falls kein Katalog-WPU gewählt wurde und Nutzer etwas eingetragen hat
        val hasWpu = result.any { it.category.equals("WPU", true) || it.subject.contains("WPU", true) }
        if (!hasWpu && fallbackWpuName.isNotBlank()) {
            result.add(
                UserCourse(
                    id = "course_wpu_${fallbackWpuName.lowercase().replace(" ", "_")}",
                    subject = "WPU",
                    name = fallbackWpuName.trim(),
                    teacher = fallbackWpuTeacher.trim(),
                    category = "WPU",
                    weekParity = fallbackWpuParity,
                    groupLabel = fallbackWpuGroup.trim(),
                    targetClasses = listOf(userClassName)
                )
            )
        }
        // 3. Fallback Ethik/Religion
        val hasRel = result.any { it.subject.contains("Ethik", true) || it.subject.contains("Religion", true) }
        if (!hasRel && fallbackRelEth.isNotBlank()) {
            result.add(
                UserCourse(
                    id = "course_rel_${fallbackRelEth.lowercase().replace(" ", "_")}",
                    subject = fallbackRelEth,
                    name = fallbackRelEth,
                    category = "RELIGION_ETHIK",
                    targetClasses = listOf(userClassName)
                )
            )
        }
        // 4. Fallback 2. Fremdsprache
        val hasLang = result.any {
            it.subject.equals("Französisch", true) ||
                it.subject.equals("Latein", true) ||
                it.subject.equals("Spanisch", true)
        }
        if (!hasLang && fallbackLang.isNotBlank()) {
            result.add(
                UserCourse(
                    id = "course_lang_${fallbackLang.lowercase()}",
                    subject = fallbackLang,
                    name = fallbackLang,
                    category = "LANGUAGE",
                    targetClasses = listOf(userClassName)
                )
            )
        }
        return result
    }

    fun finishSetup() {
        if (isSaving) return
        isSaving = true
        val finalCourses = buildFinalCourses()
        CourseRepository.setCourses(finalCourses)
        SettingsRepository.updateCoursesSetupCompleted(true)
        coroutineScope.launch {
            runCatching { BackendApiClient.syncUserCourses(finalCourses) }
            isSaving = false
            onCompleted()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            // Header mit Zurück-Button & Schritt-Anzeige
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        if (currentStep > 0) currentStep-- else onBackClicked()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_arrow_back),
                        contentDescription = "Zurück",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                Text(
                    text = "Schritt ${currentStep + 1} von 3",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                TextButton(
                    onClick = {
                        SettingsRepository.updateCoursesSetupCompleted(true)
                        onCompleted()
                    }
                ) {
                    Text("Überspringen")
                }
            }

            LinearProgressIndicator(
                progress = { (currentStep + 1) / 3f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .height(6.dp)
                    .clip(CircleShape)
            )

            Spacer(modifier = Modifier.height(12.dp))

            val stepTitle = when (currentStep) {
                0 -> "Dein WPU-Kurs"
                1 -> "Religion, Ethik & Sprache"
                else -> "Alles richtig?"
            }
            val stepSubtitle = when (currentStep) {
                0 -> "Wähle deinen WPU-Kurs inkl. Tag, Gruppe oder A/B-Woche aus, damit dein Stunden-, Vertretungs- und Klausurenplan exakt passt."
                1 -> "Gib an, welchen Religions-/Ethikkurs und welche 2. Fremdsprache du in Klasse $userClassName besuchst."
                else -> "Diese Kurse werden für deinen persönlichen Stundenplan, Vertretungsplan und deine Klausuren verwendet."
            }

            Text(
                text = stepTitle,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stepSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isLoadingCatalog) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else when (currentStep) {
                    0 -> {
                        if (wpuCatalog.isNotEmpty()) {
                            wpuCatalog.forEach { item ->
                                val isSelected = item.id in selectedCourseIds
                                CatalogCourseOptionCard(
                                    item = item,
                                    selected = isSelected,
                                    onClick = {
                                        if (isSelected) selectedCourseIds.remove(item.id)
                                        else selectedCourseIds.add(item.id)
                                    }
                                )
                            }
                        } else {
                            OutlinedTextField(
                                value = fallbackWpuName,
                                onValueChange = { fallbackWpuName = it },
                                label = { Text("WPU-Kurs (z. B. WPU Informatik)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = fallbackWpuTeacher,
                                onValueChange = { fallbackWpuTeacher = it },
                                label = { Text("Lehrerkürzel (optional, z. B. Mül)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = fallbackWpuGroup,
                                onValueChange = { fallbackWpuGroup = it },
                                label = { Text("Gruppe / Hälfte (optional, z. B. Hälfte 1)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Wochenrhythmus",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("ALL" to "Jede Woche", "A" to "A-Woche", "B" to "B-Woche").forEach { (code, label) ->
                                    FilterChip(
                                        selected = fallbackWpuParity == code,
                                        onClick = { fallbackWpuParity = code },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        if (relLangCatalog.isNotEmpty()) {
                            relLangCatalog.forEach { item ->
                                val isSelected = item.id in selectedCourseIds
                                CatalogCourseOptionCard(
                                    item = item,
                                    selected = isSelected,
                                    onClick = {
                                        if (isSelected) selectedCourseIds.remove(item.id)
                                        else selectedCourseIds.add(item.id)
                                    }
                                )
                            }
                        } else {
                            Text(
                                text = "Ethik / Religion",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Ethik", "Ev. Religion", "Kath. Religion").forEach { opt ->
                                    FilterChip(
                                        selected = fallbackRelEth == opt,
                                        onClick = { fallbackRelEth = if (fallbackRelEth == opt) "" else opt },
                                        label = { Text(opt) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "2. Fremdsprache",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Französisch", "Latein", "Spanisch").forEach { opt ->
                                    FilterChip(
                                        selected = fallbackLang == opt,
                                        onClick = { fallbackLang = if (fallbackLang == opt) "" else opt },
                                        label = { Text(opt) }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val previewCourses = buildFinalCourses()
                        if (previewCourses.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Keine speziellen Kurse ausgewählt. Du kannst jederzeit in den Einstellungen unter „Kurse & Fächer“ Änderungen vornehmen.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            previewCourses.forEach { course ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text(
                                            text = course.displayLabel(),
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (course.schedules.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = course.schedules.joinToString(" • ") { it.formatSummary() },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (currentStep < 2) {
                        currentStep++
                    } else {
                        finishSetup()
                    }
                },
                enabled = !isSaving,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(
                        text = if (currentStep < 2) "Weiter" else "Kurse speichern & starten",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogCourseOptionCard(
    item: SchoolCourseCatalogItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append(item.name.ifBlank { item.subject })
                        if (item.teacher.isNotBlank()) append(" (${item.teacher})")
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                val meta = buildList {
                    if (item.groupLabel.isNotBlank()) add(item.groupLabel)
                    if (item.room.isNotBlank()) add("Raum ${item.room}")
                    if (item.weekParity == "A") add("A-Woche")
                    if (item.weekParity == "B") add("B-Woche")
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (item.schedules.isNotEmpty()) {
                    Text(
                        text = item.schedules.joinToString(" | ") { it.formatSummary() },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
