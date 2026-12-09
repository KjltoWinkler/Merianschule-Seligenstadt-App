package de.kjltowinkler.msapp.ui.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.textCursor
import de.kjltowinkler.msapp.ui.tasks.TaskDatePickerDialog
import de.kjltowinkler.msapp.ui.tasks.TaskSubjectPickerDialog
import de.kjltowinkler.msapp.ui.tasks.TaskTimePickerDialog
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Detail- & Bearbeitungs-BottomSheet für einen Klausurtermin im Stil von `TaskEditBottomSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDetailBottomSheet(
    exam: ExamItem,
    onDismissRequest: () -> Unit,
    onUpdateExam: (ExamItem) -> Unit,
    onDeleteExam: (String) -> Unit,
    onGradeCommitted: (String) -> Unit = {},
    useMaterialYou: Boolean = true,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val coroutineScope = rememberCoroutineScope()
    val canManageClass = remember { ExamsRepository.canManageClassExams() }
    val isProtectedAdminExam = exam.isClassExam || exam.id.startsWith("school_exam_")
    val isReadOnlyClassMeta = exam.isClassExam && !canManageClass

    var title by remember(exam.id) { mutableStateOf(exam.title) }
    var description by remember(exam.id) { mutableStateOf(exam.description) }
    var isDetailsExpanded by remember(exam.id) { mutableStateOf(exam.description.isNotBlank()) }
    var subject by remember(exam.id) { mutableStateOf(exam.subject) }
    var dateIso by remember(exam.id) { mutableStateOf(exam.date) }
    var time by remember(exam.id) { mutableStateOf(exam.time) }
    var room by remember(exam.id) { mutableStateOf(exam.room) }
    val initialGrade = remember(exam.id) { exam.grade.trim() }
    var grade by remember(exam.id) { mutableStateOf(exam.grade) }

    var showSubjectPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val sheetContainerColor = if (useMaterialYou) colorScheme.surfaceContainerLow else Color(0xFF141914)
    val brickBackgroundColor = if (useMaterialYou) colorScheme.surfaceContainer else Color(0xFF202820)
    val dragHandleColor = if (useMaterialYou) colorScheme.onSurfaceVariant.copy(alpha = 0.4f) else Color(0xFF5E655C)
    val metaIconTint = if (useMaterialYou) colorScheme.primary else Color(0xFF9CA599)
    val destructiveIconTint = Color(0xFFFF716C)

    val topBrickShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 3.dp, bottomEnd = 3.dp)
    val middleBrickShape = RoundedCornerShape(3.dp)
    val bottomBrickShape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
    val singleBrickShape = RoundedCornerShape(20.dp)

    fun saveChanges(
        newTitle: String = title,
        newDescription: String = description,
        newSubject: String = subject,
        newDateIso: String = dateIso,
        newTime: String = time,
        newRoom: String = room,
        newGrade: String = grade
    ) {
        val updated = exam.copy(
            title = if (isReadOnlyClassMeta) exam.title else newTitle.trim().ifBlank { exam.title },
            description = if (isReadOnlyClassMeta) exam.description else newDescription.trim(),
            subject = if (isReadOnlyClassMeta) exam.subject else newSubject.trim(),
            date = if (isReadOnlyClassMeta) exam.date else newDateIso,
            time = if (isReadOnlyClassMeta) exam.time else newTime.trim(),
            room = if (isReadOnlyClassMeta) exam.room else newRoom.trim(),
            grade = newGrade.trim()
        )
        onUpdateExam(updated)
    }

    val contentOffsetY = remember { Animatable(100f) }
    LaunchedEffect(Unit) {
        contentOffsetY.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 350, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f))
        )
    }

    ModalBottomSheet(
        onDismissRequest = {
            saveChanges()
            val trimmedGrade = grade.trim()
            if (trimmedGrade.isNotBlank() && trimmedGrade != initialGrade) {
                onGradeCommitted(trimmedGrade)
            }
            onDismissRequest()
        },
        sheetState = sheetState,
        containerColor = sheetContainerColor,
        contentColor = colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(dragHandleColor)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .graphicsLayer { translationY = contentOffsetY.value }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Titel
            BasicTextField(
                value = title,
                onValueChange = {
                    if (!isReadOnlyClassMeta) {
                        title = it
                        saveChanges(newTitle = it)
                    }
                },
                readOnly = isReadOnlyClassMeta,
                textStyle = TextStyle(
                    fontFamily = getQuicksandFontFamily(),
                    color = colorScheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = if (isReadOnlyClassMeta) SolidColor(Color.Transparent) else SolidColor(colorScheme.primary),
                singleLine = false,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!isReadOnlyClassMeta) Modifier.textCursor() else Modifier)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Statuszeilen
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (exam.isClassExam) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_school),
                            contentDescription = null,
                            tint = metaIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Klassenarbeit (${exam.targetClass.ifBlank { "Klasse" }})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (dateIso.isNotBlank()) {
                    val shortDate = ExamsRepository.formatShortDate(dateIso)
                    val countdown = ExamsRepository.formatCountdownLabel(dateIso)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_event_upcoming),
                            contentDescription = null,
                            tint = metaIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Termin: $shortDate ($countdown)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Optionen-Bricks (analog zu TaskEditBottomSheet)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // Brick 1: Themen & Lernstoff
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(topBrickShape)
                        .background(brickBackgroundColor)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isDetailsExpanded = !isDetailsExpanded }
                            .handCursor()
                            .defaultMinSize(minHeight = 54.dp)
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_subject),
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (description.isNotBlank()) "Themen & Lernstoff" else "Themen & Lernstoff hinzufügen",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (description.isNotBlank()) colorScheme.onSurface else colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = isDetailsExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 52.dp, end = 16.dp, bottom = 16.dp)
                        ) {
                            if (description.isEmpty()) {
                                Text(
                                    text = if (isReadOnlyClassMeta) "Keine Themen eingetragen" else "Themen, Seiten oder Hinweise…",
                                    fontSize = 14.sp,
                                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            BasicTextField(
                                value = description,
                                onValueChange = {
                                    if (!isReadOnlyClassMeta) {
                                        description = it
                                        saveChanges(newDescription = it)
                                    }
                                },
                                readOnly = isReadOnlyClassMeta,
                                textStyle = TextStyle(fontSize = 14.sp, color = colorScheme.onSurface),
                                cursorBrush = if (isReadOnlyClassMeta) SolidColor(Color.Transparent) else SolidColor(colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (!isReadOnlyClassMeta) Modifier.textCursor() else Modifier)
                            )
                        }
                    }
                }

                // Brick 2: Fach
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(middleBrickShape)
                        .background(brickBackgroundColor)
                        .then(if (!isReadOnlyClassMeta) Modifier.clickable { showSubjectPicker = true }.handCursor() else Modifier)
                        .defaultMinSize(minHeight = 54.dp)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_apps),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = subject.ifBlank { "Fach auswählen" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (subject.isNotBlank()) colorScheme.onSurface else colorScheme.onSurfaceVariant
                    )
                }

                // Brick 3: Datum
                val parsedDate = parseIsoDate(dateIso)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(middleBrickShape)
                        .background(brickBackgroundColor)
                        .then(if (!isReadOnlyClassMeta) Modifier.clickable { showDatePicker = true }.handCursor() else Modifier)
                        .defaultMinSize(minHeight = 54.dp)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_calendar_event),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = parsedDate?.formattedCompletedGerman() ?: "Datum hinzufügen",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (parsedDate != null) colorScheme.onSurface else colorScheme.onSurfaceVariant
                    )
                }

                // Brick 4: Uhrzeit
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(middleBrickShape)
                        .background(brickBackgroundColor)
                        .then(if (!isReadOnlyClassMeta) Modifier.clickable { showTimePicker = true }.handCursor() else Modifier)
                        .defaultMinSize(minHeight = 54.dp)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_access_time),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (time.isNotBlank()) "$time Uhr" else "Uhrzeit hinzufügen",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (time.isNotBlank()) colorScheme.onSurface else colorScheme.onSurfaceVariant
                    )
                }

                // Brick 5: Raum
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(middleBrickShape)
                        .background(brickBackgroundColor)
                        .defaultMinSize(minHeight = 54.dp)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_location_on),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (room.isEmpty()) {
                            Text(
                                text = "Raum hinzufügen",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = room,
                            onValueChange = {
                                if (!isReadOnlyClassMeta) {
                                    room = it
                                    saveChanges(newRoom = it)
                                }
                            },
                            readOnly = isReadOnlyClassMeta,
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colorScheme.onSurface),
                            cursorBrush = if (isReadOnlyClassMeta) SolidColor(Color.Transparent) else SolidColor(colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Brick 6: Note / Ergebnis (erst eintragbar, wenn die Klausur bereits geschrieben wurde)
                val canEnterGrade = remember(dateIso) {
                    val daysLeft = ExamsRepository.daysUntilExam(dateIso)
                    daysLeft != null && daysLeft < 0
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(if (isProtectedAdminExam) bottomBrickShape else middleBrickShape)
                        .background(brickBackgroundColor)
                        .defaultMinSize(minHeight = 54.dp)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_school),
                        contentDescription = null,
                        tint = when {
                            grade.isNotBlank() -> colorScheme.primary
                            !canEnterGrade -> colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            else -> colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (grade.isEmpty()) {
                            Text(
                                text = if (canEnterGrade) "Note / Ergebnis eintragen" else "Note erst nach der Klausur eintragbar",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (canEnterGrade) colorScheme.onSurfaceVariant else colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }
                        BasicTextField(
                            value = grade,
                            onValueChange = {
                                if (canEnterGrade) {
                                    grade = it
                                    saveChanges(newGrade = it)
                                }
                            },
                            enabled = canEnterGrade,
                            readOnly = !canEnterGrade,
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colorScheme.onSurface),
                            cursorBrush = if (canEnterGrade) SolidColor(colorScheme.primary) else SolidColor(Color.Transparent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (canEnterGrade) Modifier.textCursor() else Modifier)
                        )
                    }
                }

                // Brick 7: Löschen (nicht für vom Admin-Panel erstellte Klausurtermine)
                if (!isProtectedAdminExam) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(bottomBrickShape)
                            .background(brickBackgroundColor)
                            .clickable { showDeleteConfirmDialog = true }
                            .handCursor()
                            .defaultMinSize(minHeight = 54.dp)
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_delete),
                            contentDescription = null,
                            tint = destructiveIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Löschen",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = destructiveIconTint
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog && !isProtectedAdminExam) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            icon = {
                Icon(
                    painter = painterResource(Res.drawable.ic_delete),
                    contentDescription = null,
                    tint = destructiveIconTint,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(text = "Klausurtermin löschen?", fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    text = "Möchtest du „${exam.subject.ifBlank { "Klausur" }} – ${exam.title}“ wirklich unwiderruflich löschen?",
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        coroutineScope.launch {
                            sheetState.hide()
                        }.invokeOnCompletion {
                            onDeleteExam(exam.id)
                            onDismissRequest()
                        }
                    },
                    modifier = Modifier.handCursor()
                ) {
                    Text(text = "Löschen", color = destructiveIconTint, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirmDialog = false },
                    modifier = Modifier.handCursor()
                ) {
                    Text(text = "Abbrechen", color = colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showSubjectPicker && !isReadOnlyClassMeta) {
        TaskSubjectPickerDialog(
            selectedSubject = subject,
            onSubjectSelected = {
                subject = it
                saveChanges(newSubject = it)
                showSubjectPicker = false
            },
            onDismissRequest = { showSubjectPicker = false }
        )
    }

    if (showDatePicker && !isReadOnlyClassMeta) {
        TaskDatePickerDialog(
            selectedDate = parseIsoDate(dateIso),
            onDateSelected = { selected: SimpleDate? ->
                val newIso = selected?.toIsoString() ?: ""
                dateIso = newIso
                saveChanges(newDateIso = newIso)
                showDatePicker = false
            },
            onDismissRequest = { showDatePicker = false }
        )
    }

    if (showTimePicker && !isReadOnlyClassMeta) {
        val parts = time.split(":")
        val initHour = parts.getOrNull(0)?.toIntOrNull() ?: 8
        val initMin = parts.getOrNull(1)?.toIntOrNull() ?: 0
        TaskTimePickerDialog(
            initialHour = initHour,
            initialMinute = initMin,
            onTimeSelected = { h, m ->
                val formatted = "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
                time = formatted
                saveChanges(newTime = formatted)
                showTimePicker = false
            },
            onDismissRequest = { showTimePicker = false }
        )
    }
}
