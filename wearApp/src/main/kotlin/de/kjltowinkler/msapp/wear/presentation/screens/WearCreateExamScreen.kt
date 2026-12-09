package de.kjltowinkler.msapp.wear.presentation.screens

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.DatePicker
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.TimePickerType
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import androidx.wear.compose.ui.tooling.preview.WearPreviewFontScales
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender
import de.kjltowinkler.msapp.data.courses.CourseRepository
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.wear.R
import de.kjltowinkler.msapp.wear.presentation.theme.GoogleSansRounded
import de.kjltowinkler.msapp.wear.presentation.theme.WearAppTheme
import java.time.LocalDate
import java.time.LocalTime

private enum class WearExamStep {
    FORM,
    PICK_SUBJECT,
    PICK_DATE,
    PICK_TIME
}

/**
 * Wear OS Screen zum Eintragen oder Bearbeiten eines Klausurtermins.
 */
@Composable
fun WearCreateExamScreen(
    examId: String? = null,
    onDone: () -> Unit = {}
) {
    val existing = remember(examId) {
        examId?.let { id -> ExamsRepository.exams.firstOrNull { it.id == id } }
    }
    val isEditing = existing != null
    val canEditMeta = !isEditing || !existing.isClassExam || ExamsRepository.canManageClassExams()

    var subject by remember(existing) { mutableStateOf(existing?.subject ?: "Mathematik") }
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var dateIso by remember(existing) {
        mutableStateOf(existing?.date?.ifBlank { getTodayDate().plusDays(7).toIsoString() }
            ?: getTodayDate().plusDays(7).toIsoString())
    }
    var time by remember(existing) { mutableStateOf(existing?.time ?: "") }
    var room by remember(existing) { mutableStateOf(existing?.room ?: "") }
    var grade by remember(existing) { mutableStateOf(existing?.grade ?: "") }
    var currentStep by remember { mutableStateOf(WearExamStep.FORM) }

    val titleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val results = RemoteInput.getResultsFromIntent(result.data)
            val text = results?.getCharSequence("exam_title")?.toString()?.trim()
            if (!text.isNullOrBlank()) title = text
        }
    }

    val roomLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val results = RemoteInput.getResultsFromIntent(result.data)
            val text = results?.getCharSequence("exam_room")?.toString()?.trim()
            if (text != null) room = text
        }
    }

    val gradeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val results = RemoteInput.getResultsFromIntent(result.data)
            val text = results?.getCharSequence("exam_grade")?.toString()?.trim()
            if (text != null) grade = text
        }
    }

    fun launchRemoteInput(key: String, label: String, current: String, launcher: androidx.activity.result.ActivityResultLauncher<Intent>) {
        val remoteInputs = listOf(
            RemoteInput.Builder(key)
                .setLabel(label)
                .wearableExtender {
                    setEmojisAllowed(false)
                    setInputActionType(EditorInfo.IME_ACTION_DONE)
                }
                .build()
        )
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, remoteInputs)
        launcher.launch(intent)
    }

    when (currentStep) {
        WearExamStep.PICK_SUBJECT -> {
            val defaultSubjects = listOf("Deutsch", "Englisch", "Mathematik", "Biologie", "Physik", "Chemie", "Geschichte", "Politik", "Ethik", "Informatik")
            val userSubjects = CourseRepository.courses.map { it.subject }.filter { it.isNotBlank() }
            val allSubjects = (userSubjects + defaultSubjects).distinct()
            val listState = rememberTransformingLazyColumnState()
            val spec = rememberTransformationSpec()

            ScreenScaffold(scrollState = listState) { padding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = padding.calculateStartPadding(LocalLayoutDirection.current),
                        top = padding.calculateTopPadding() + 18.dp,
                        end = padding.calculateEndPadding(LocalLayoutDirection.current),
                        bottom = padding.calculateBottomPadding() + 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        ListHeader(
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier.transformedHeight(this, spec)
                        ) {
                            Text("Fach wählen", fontFamily = GoogleSansRounded)
                        }
                    }
                    items(allSubjects) { itemSubject ->
                        FilledTonalButton(
                            onClick = {
                                subject = itemSubject
                                currentStep = WearExamStep.FORM
                            },
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, spec),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (itemSubject == subject) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer
                            )
                        ) {
                            Text(itemSubject, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        WearExamStep.PICK_DATE -> {
            val parsed = parseIsoDate(dateIso)
            val initDate = if (parsed != null) {
                LocalDate.of(parsed.year, parsed.monthNumber, parsed.dayOfMonth)
            } else {
                LocalDate.now().plusDays(7)
            }
            DatePicker(
                initialDate = initDate,
                onDatePicked = { picked ->
                    dateIso = SimpleDate(picked.year, picked.monthValue, picked.dayOfMonth).toIsoString()
                    currentStep = WearExamStep.FORM
                }
            )
        }

        WearExamStep.PICK_TIME -> {
            val parts = time.split(":")
            val initHour = parts.getOrNull(0)?.toIntOrNull() ?: 8
            val initMin = parts.getOrNull(1)?.toIntOrNull() ?: 0
            TimePicker(
                initialTime = LocalTime.of(initHour.coerceIn(0, 23), initMin.coerceIn(0, 59)),
                timePickerType = TimePickerType.HoursMinutes24H,
                onTimePicked = { picked ->
                    time = "${picked.hour.toString().padStart(2, '0')}:${picked.minute.toString().padStart(2, '0')}"
                    currentStep = WearExamStep.FORM
                }
            )
        }

        WearExamStep.FORM -> {
            val listState = rememberTransformingLazyColumnState()
            val spec = rememberTransformationSpec()
            val formattedDate = remember(dateIso) {
                parseIsoDate(dateIso)?.formattedGerman() ?: dateIso
            }

            ScreenScaffold(
                scrollState = listState,
                edgeButton = {
                    EdgeButton(
                        onClick = {
                            val effectiveTitle = title.trim().ifBlank {
                                if (subject.isNotBlank()) "Klausur $subject" else "Klausur"
                            }
                            if (existing != null) {
                                ExamsRepository.updateExam(
                                    existing.copy(
                                        subject = if (canEditMeta) subject else existing.subject,
                                        title = if (canEditMeta) effectiveTitle else existing.title,
                                        date = if (canEditMeta) dateIso else existing.date,
                                        time = if (canEditMeta) time else existing.time,
                                        room = if (canEditMeta) room else existing.room,
                                        grade = grade
                                    )
                                )
                            } else {
                                ExamsRepository.addExam(
                                    subject = subject,
                                    title = effectiveTitle,
                                    date = dateIso,
                                    time = time,
                                    room = room,
                                    grade = grade
                                )
                            }
                            onDone()
                        },
                        buttonSize = EdgeButtonSize.Medium
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = "Speichern",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            ) { padding ->
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = padding.calculateStartPadding(LocalLayoutDirection.current),
                        top = padding.calculateTopPadding() + 18.dp,
                        end = padding.calculateEndPadding(LocalLayoutDirection.current),
                        bottom = padding.calculateBottomPadding()
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        ListHeader(
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier.transformedHeight(this, spec)
                        ) {
                            Text(
                                text = if (isEditing) "Klausur bearbeiten" else "Neue Klausur",
                                fontFamily = GoogleSansRounded,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (canEditMeta) {
                        item {
                            WearFormOptionButton(
                                label = "Fach",
                                value = subject.ifBlank { "Wählen" },
                                onClick = { currentStep = WearExamStep.PICK_SUBJECT },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec)
                            )
                        }

                        item {
                            WearFormOptionButton(
                                label = "Titel",
                                value = title.ifBlank { "Eingeben" },
                                onClick = { launchRemoteInput("exam_title", "Titel / Thema", title, titleLauncher) },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec)
                            )
                        }

                        item {
                            WearFormOptionButton(
                                label = "Datum",
                                value = formattedDate,
                                onClick = { currentStep = WearExamStep.PICK_DATE },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec)
                            )
                        }

                        item {
                            WearFormOptionButton(
                                label = "Uhrzeit",
                                value = time.ifBlank { "Optional" },
                                onClick = { currentStep = WearExamStep.PICK_TIME },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec)
                            )
                        }

                        item {
                            WearFormOptionButton(
                                label = "Raum",
                                value = room.ifBlank { "Optional" },
                                onClick = { launchRemoteInput("exam_room", "Raum (z. B. B204)", room, roomLauncher) },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec)
                            )
                        }
                    }

                    item {
                        WearFormOptionButton(
                            label = "Note",
                            value = grade.ifBlank { "Nachtragen" },
                            onClick = { launchRemoteInput("exam_grade", "Note / Punkte", grade, gradeLauncher) },
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, spec)
                        )
                    }

                    if (isEditing && canEditMeta && existing?.isClassExam != true && existing?.id?.startsWith("school_exam_") != true) {
                        item {
                            FilledTonalButton(
                                onClick = {
                                    ExamsRepository.deleteExam(existing.id)
                                    onDone()
                                },
                                transformation = SurfaceTransformation(spec),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, spec),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Löschen", maxLines = 1)
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WearFormOptionButton(
    label: String,
    value: String,
    onClick: () -> Unit,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        transformation = transformation,
        modifier = modifier,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun WearCreateExamScreenPreview() {
    WearAppTheme {
        WearCreateExamScreen()
    }
}
