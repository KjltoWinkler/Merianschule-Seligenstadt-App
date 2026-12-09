package de.kjltowinkler.msapp.ui.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.theme.getGoogleSansFlexFontFamily
import de.kjltowinkler.msapp.ui.components.PredictiveBackContainer
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.textCursor
import de.kjltowinkler.msapp.ui.tasks.NewTaskChip
import de.kjltowinkler.msapp.ui.tasks.TaskDatePickerDialog
import de.kjltowinkler.msapp.ui.tasks.TaskSubjectPickerDialog
import de.kjltowinkler.msapp.ui.tasks.TaskTimePickerDialog
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Einheitliches Modal (Dialog auf Desktop/Web, tastaturgebundenes BottomSheet wie bei Aufgaben auf Mobile)
 * zum Erstellen oder Bearbeiten eines Klausurtermins.
 */
@Composable
fun ExamEditorModal(
    existingExam: ExamItem? = null,
    isDesktop: Boolean = false,
    onDismiss: () -> Unit,
    onSaved: (ExamItem) -> Unit = {}
) {
    val isEditing = existingExam != null
    var subject by remember(existingExam) { mutableStateOf(existingExam?.subject ?: "") }
    var title by remember(existingExam) { mutableStateOf(existingExam?.title ?: "") }
    var description by remember(existingExam) { mutableStateOf(existingExam?.description ?: "") }
    var selectedDate by remember(existingExam) {
        mutableStateOf<SimpleDate?>(
            existingExam?.date?.takeIf { it.isNotBlank() }?.let { parseIsoDate(it) }
        )
    }

    val initialTimeParts = remember(existingExam) {
        val raw = existingExam?.time?.trim().orEmpty()
        if (raw.contains(":")) {
            val parts = raw.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull()
            val m = parts.getOrNull(1)?.take(2)?.toIntOrNull()
            if (h != null && m != null) h to m else null
        } else null
    }
    var selectedHour by remember(existingExam) { mutableStateOf(initialTimeParts?.first) }
    var selectedMinute by remember(existingExam) { mutableStateOf(initialTimeParts?.second) }

    var room by remember(existingExam) { mutableStateOf(existingExam?.room ?: "") }
    var grade by remember(existingExam) { mutableStateOf(existingExam?.grade ?: "") }
    var isClassExam by remember(existingExam) { mutableStateOf(existingExam?.isClassExam ?: false) }
    var targetClass by remember(existingExam) {
        mutableStateOf(
            existingExam?.targetClass?.ifBlank { BackendApiClient.currentUser?.className ?: "09AR" }
                ?: BackendApiClient.currentUser?.className ?: "09AR"
        )
    }

    var showDetails by remember(existingExam) {
        mutableStateOf(
            !existingExam?.description.isNullOrBlank() ||
                !existingExam?.room.isNullOrBlank() ||
                !existingExam?.grade.isNullOrBlank()
        )
    }
    var showSubjectPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val canManageClass = remember { ExamsRepository.canManageClassExams() }
    val isReadOnlyClassMeta = isEditing && (existingExam?.isClassExam == true) && !canManageClass

    val titleFocusRequester = remember { FocusRequester() }
    val detailsFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    val enterTransition = remember { Animatable(1f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var isDismissing by remember { mutableStateOf(false) }
    var lastFocusedIsDetails by remember { mutableStateOf(false) }

    if (!isDesktop) {
        LaunchedEffect(Unit) {
            if (!isReadOnlyClassMeta) {
                titleFocusRequester.requestFocus()
                keyboardController?.show()
            }
        }
        LaunchedEffect(Unit) {
            enterTransition.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = 350,
                    easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
                )
            )
        }
        LaunchedEffect(showDetails) {
            if (!isDismissing && !isReadOnlyClassMeta) {
                if (showDetails) {
                    lastFocusedIsDetails = true
                    detailsFocusRequester.requestFocus()
                    keyboardController?.show()
                } else {
                    lastFocusedIsDetails = false
                    titleFocusRequester.requestFocus()
                    keyboardController?.show()
                }
            }
        }
        LaunchedEffect(showDatePicker, showTimePicker, showSubjectPicker, isDismissing) {
            if (!isDismissing && !isReadOnlyClassMeta && !showDatePicker && !showTimePicker && !showSubjectPicker) {
                kotlinx.coroutines.delay(60)
                val target = if (lastFocusedIsDetails && showDetails) detailsFocusRequester else titleFocusRequester
                target.requestFocus()
                keyboardController?.show()
            }
        }
    }

    fun dismissSheet(onFinished: () -> Unit = onDismiss) {
        if (isDesktop) {
            onFinished()
        } else {
            isDismissing = true
            coroutineScope.launch {
                keyboardController?.hide()
                enterTransition.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 200,
                        easing = FastOutSlowInEasing
                    )
                )
                onFinished()
            }
        }
    }

    val formattedTime = if (selectedHour != null && selectedMinute != null) {
        "${selectedHour.toString().padStart(2, '0')}:${selectedMinute.toString().padStart(2, '0')}"
    } else ""

    val saveExam = {
        val effectiveTitle = title.trim().ifBlank {
            if (subject.isNotBlank()) "Klausur ${subject.trim()}" else ""
        }
        if (effectiveTitle.isBlank()) {
            validationError = "Bitte gib mindestens ein Fach oder einen Titel an."
        } else {
            val effectiveDateIso = selectedDate?.toIsoString() ?: ""
            val saved = if (existingExam != null) {
                val updated = existingExam.copy(
                    subject = if (isReadOnlyClassMeta) existingExam.subject else subject.trim(),
                    title = if (isReadOnlyClassMeta) existingExam.title else effectiveTitle,
                    description = if (isReadOnlyClassMeta) existingExam.description else description.trim(),
                    date = if (isReadOnlyClassMeta) existingExam.date else effectiveDateIso,
                    time = if (isReadOnlyClassMeta) existingExam.time else formattedTime,
                    room = if (isReadOnlyClassMeta) existingExam.room else room.trim(),
                    grade = grade.trim(),
                    targetClass = if (isClassExam && canManageClass) targetClass.trim() else existingExam.targetClass
                )
                ExamsRepository.updateExam(updated)
                updated
            } else {
                ExamsRepository.addExam(
                    subject = subject.trim(),
                    title = effectiveTitle,
                    description = description.trim(),
                    date = effectiveDateIso,
                    time = formattedTime,
                    room = room.trim(),
                    grade = grade.trim(),
                    isClassExam = isClassExam && canManageClass,
                    targetClass = targetClass.trim()
                )
            }
            dismissSheet {
                onSaved(saved)
                onDismiss()
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme

    val sheetBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isDesktop) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 16.dp)
        ) {
            if (isDesktop) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEditing) "Klausurtermin bearbeiten" else "Neuer Klausurtermin",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.handCursor()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = "Schließen"
                        )
                    }
                }
            }

            if (isReadOnlyClassMeta) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Text(
                        text = "Offizielle Klassenarbeit (${existingExam?.targetClass ?: "Klasse"}). Du kannst hier deine Note anpassen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 1. Titel-Eingabezeile (identisch zu NewTaskBottomSheet)
            val titleTextStyle = TextStyle(
                fontFamily = getGoogleSansFlexFontFamily(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Normal,
                color = colorScheme.onSurface
            )
            BasicTextField(
                value = title,
                onValueChange = {
                    if (!isReadOnlyClassMeta) {
                        title = it
                        validationError = null
                    }
                },
                enabled = !isReadOnlyClassMeta,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(titleFocusRequester)
                    .textCursor(),
                textStyle = titleTextStyle,
                cursorBrush = SolidColor(colorScheme.primary),
                singleLine = true,
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (title.isEmpty()) {
                            Text(
                                text = if (isEditing) "Klausurtermin" else "Neuer Klausurtermin",
                                style = titleTextStyle.copy(
                                    color = colorScheme.onSurface.copy(alpha = 0.6f)
                                )
                            )
                        }
                        innerTextField()
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = if (showDetails) ImeAction.Next else ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onNext = {
                        if (showDetails) {
                            lastFocusedIsDetails = true
                            detailsFocusRequester.requestFocus()
                        }
                    },
                    onDone = {
                        if (!isDesktop) keyboardController?.show()
                    }
                )
            )

            // 2. Ausklappbare Details (Themen, Raum, Note)
            AnimatedVisibility(visible = showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(modifier = Modifier.height(2.dp))
                    val detailsTextStyle = TextStyle(
                        fontFamily = getGoogleSansFlexFontFamily(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        color = colorScheme.onSurface
                    )
                    BasicTextField(
                        value = description,
                        onValueChange = { if (!isReadOnlyClassMeta) description = it },
                        enabled = !isReadOnlyClassMeta,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(detailsFocusRequester)
                            .textCursor(),
                        textStyle = detailsTextStyle,
                        cursorBrush = SolidColor(colorScheme.primary),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (description.isEmpty()) {
                                    Text(
                                        text = "Themen & Lernstoff hinzufügen",
                                        style = detailsTextStyle.copy(
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                                innerTextField()
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isDesktop) keyboardController?.show()
                            }
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = room,
                            onValueChange = { if (!isReadOnlyClassMeta) room = it },
                            label = { Text("Raum") },
                            placeholder = { Text("z. B. B204") },
                            enabled = !isReadOnlyClassMeta,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = grade,
                            onValueChange = { grade = it },
                            label = { Text("Note / Ergebnis") },
                            placeholder = { Text("z. B. 2+") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Chips für Fach, Datum und Uhrzeit (identisch zu NewTaskBottomSheet)
            if (subject.isNotBlank() || selectedDate != null || (selectedHour != null && selectedMinute != null)) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (subject.isNotBlank()) {
                        NewTaskChip(
                            text = subject,
                            onClick = { if (!isReadOnlyClassMeta) showSubjectPicker = true },
                            onRemove = { if (!isReadOnlyClassMeta) subject = "" },
                            contentDescription = "Fach entfernen"
                        )
                    }

                    selectedDate?.let { date ->
                        NewTaskChip(
                            text = date.formattedCompletedGerman(),
                            onClick = { if (!isReadOnlyClassMeta) showDatePicker = true },
                            onRemove = { if (!isReadOnlyClassMeta) selectedDate = null },
                            contentDescription = "Datum entfernen"
                        )
                    }

                    if (selectedHour != null && selectedMinute != null) {
                        NewTaskChip(
                            text = "$formattedTime Uhr",
                            onClick = { if (!isReadOnlyClassMeta) showTimePicker = true },
                            onRemove = {
                                if (!isReadOnlyClassMeta) {
                                    selectedHour = null
                                    selectedMinute = null
                                }
                            },
                            contentDescription = "Uhrzeit entfernen"
                        )
                    }
                }
            }

            // Klassenarbeit-Option für Admins/Lehrkräfte
            if (canManageClass && (!isEditing || existingExam?.isClassExam == true)) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { isClassExam = !isClassExam }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Für ganze Klasse eintragen",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = "Erscheint automatisch bei allen Schülern der Klasse",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = isClassExam, onCheckedChange = { isClassExam = it })
                }

                if (isClassExam) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = targetClass,
                        onValueChange = { targetClass = it },
                        label = { Text("Zielklasse") },
                        placeholder = { Text("z. B. 09AR") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (validationError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = validationError!!,
                    color = colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 4. Untere Aktionsleiste (identisch zu NewTaskBottomSheet)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showDetails = !showDetails },
                        modifier = Modifier.handCursor()
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_subject),
                            contentDescription = "Details hinzufügen",
                            tint = if (showDetails) colorScheme.primary else colorScheme.onSurfaceVariant
                        )
                    }

                    if (!isReadOnlyClassMeta) {
                        IconButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.handCursor()
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_calendar_event),
                                contentDescription = "Datum wählen",
                                tint = if (selectedDate != null) colorScheme.primary else colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = { showTimePicker = true },
                            modifier = Modifier.handCursor()
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_access_time),
                                contentDescription = "Uhrzeit wählen",
                                tint = if (selectedHour != null && selectedMinute != null) colorScheme.primary else colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = { showSubjectPicker = true },
                            modifier = Modifier.handCursor()
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_apps),
                                contentDescription = "Fach wählen",
                                tint = if (subject.isNotBlank()) colorScheme.primary else colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                TextButton(
                    onClick = saveExam,
                    enabled = title.isNotBlank() || subject.isNotBlank(),
                    modifier = Modifier.handCursor()
                ) {
                    Text(
                        text = if (isEditing) "Speichern" else "Eintragen",
                        style = TextStyle(
                            fontFamily = getGoogleSansFlexFontFamily(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }
        }
    }

    if (isDesktop) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(min = 380.dp, max = 540.dp)
                    .padding(16.dp),
                shape = RoundedCornerShape(24.dp),
                color = colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp
            ) {
                sheetBody()
            }
        }
    } else {
        PredictiveBackContainer(
            enabled = !showDatePicker && !showTimePicker && !showSubjectPicker,
            onBack = { dismissSheet() },
            maxScaleReduction = 0.05f,
            modifier = Modifier.fillMaxSize()
        ) { backProgress ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = (((1f - backProgress) * (1f - enterTransition.value) * 0.5f)).coerceAtLeast(0f)
                        )
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        dismissSheet()
                    }
            )

            val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val bottomInset = maxOf(imeBottom, navBottom)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomInset),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                        .graphicsLayer {
                            translationY = if (sheetHeightPx > 0f) {
                                enterTransition.value * sheetHeightPx
                            } else {
                                enterTransition.value * 500f
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isReadOnlyClassMeta) {
                                val target = if (lastFocusedIsDetails && showDetails) detailsFocusRequester else titleFocusRequester
                                target.requestFocus()
                                keyboardController?.show()
                            }
                        },
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = colorScheme.surfaceContainerHigh,
                    contentColor = colorScheme.onSurface,
                    shadowElevation = 8.dp
                ) {
                    sheetBody()
                }
            }
        }
    }

    if (showSubjectPicker) {
        TaskSubjectPickerDialog(
            selectedSubject = subject,
            onSubjectSelected = {
                subject = it
                validationError = null
                showSubjectPicker = false
            },
            onDismissRequest = { showSubjectPicker = false }
        )
    }

    if (showDatePicker) {
        TaskDatePickerDialog(
            selectedDate = selectedDate,
            onDateSelected = { selected ->
                selectedDate = selected
                showDatePicker = false
            },
            onDismissRequest = { showDatePicker = false }
        )
    }

    if (showTimePicker) {
        TaskTimePickerDialog(
            initialHour = selectedHour ?: 8,
            initialMinute = selectedMinute ?: 0,
            onTimeSelected = { h, m ->
                selectedHour = h
                selectedMinute = m
                showTimePicker = false
            },
            onDismissRequest = { showTimePicker = false }
        )
    }
}
