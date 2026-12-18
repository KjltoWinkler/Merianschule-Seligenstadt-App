package de.kjltowinkler.msapp.ui.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.exam.ExamsRepository
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.theme.screenCardContainerColor
import de.kjltowinkler.msapp.ui.components.AppSnackbarManager
import de.kjltowinkler.msapp.ui.components.InfinitePagerHelper
import de.kjltowinkler.msapp.ui.components.ReorderTabsBottomSheet
import de.kjltowinkler.msapp.ui.components.TabCountBadge
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.loadEnumTabOrder
import de.kjltowinkler.msapp.ui.components.saveEnumTabOrder
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

enum class ExamFilter(val label: String) {
    ALL("Anstehend"),
    GRADED_OR_PAST("Vergangen / Benotet"),
    ARCHIVED("Archiv")
}

@Composable
private fun SwipeableExamItem(
    exam: ExamItem,
    cardShape: Shape,
    allowArchive: Boolean = false,
    gradeEffectSentiment: GradeSentiment? = null,
    gradeEffectTriggerKey: Long = 0L,
    onGradeEffectFinished: () -> Unit = {},
    onRequestDelete: (ExamItem) -> Unit,
    onRequestArchive: (ExamItem) -> Unit,
    onRequestUnarchive: (ExamItem) -> Unit,
    onItemClick: () -> Unit,
    onQuickGrade: () -> Unit,
    modifier: Modifier = Modifier,
    onDragActiveChange: ((Boolean) -> Unit)? = null
) {
    val deleteAction = de.kjltowinkler.msapp.ui.components.SwipeRevealAction(
        backgroundColor = Color(0xFFFF716C),
        iconPainter = painterResource(Res.drawable.ic_delete),
        iconTint = Color(0xFF3B0808),
        contentDescription = "Löschen",
        animateOut = false,
        onAction = { onRequestDelete(exam) }
    )
    val archiveAction = de.kjltowinkler.msapp.ui.components.SwipeRevealAction(
        backgroundColor = Color(0xFF6DD58C),
        iconPainter = painterResource(Res.drawable.ic_archive),
        iconTint = Color(0xFF0A3818),
        contentDescription = "Archivieren",
        animateOut = true,
        onAction = { onRequestArchive(exam) }
    )
    val unarchiveAction = de.kjltowinkler.msapp.ui.components.SwipeRevealAction(
        backgroundColor = Color(0xFF00AFFE),
        iconPainter = painterResource(Res.drawable.ic_unarchive),
        iconTint = Color(0xFF002438),
        contentDescription = "Aus Archiv entfernen",
        animateOut = true,
        onAction = { onRequestUnarchive(exam) }
    )

    val leftAction = if (exam.isArchived) unarchiveAction else archiveAction
    val isProtectedAdminExam = exam.isClassExam || exam.id.startsWith("school_exam_")

    de.kjltowinkler.msapp.ui.components.SwipeRevealItem(
        itemKey = exam.id,
        backgroundColor = leftAction.backgroundColor,
        iconPainter = leftAction.iconPainter,
        iconTint = leftAction.iconTint,
        iconContentDescription = leftAction.contentDescription,
        onAction = leftAction.onAction,
        animateOutOnAction = leftAction.animateOut,
        enableStartToEnd = !isProtectedAdminExam,
        enableEndToStart = !isProtectedAdminExam || exam.isArchived || allowArchive,
        startToEndAction = deleteAction,
        endToStartAction = leftAction,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp),
        onDragActiveChange = onDragActiveChange
    ) {
        ExamCardGradeEffect(
            sentiment = gradeEffectSentiment,
            triggerKey = gradeEffectTriggerKey,
            onFinished = onGradeEffectFinished
        ) {
            ExamItemCard(
                exam = exam,
                shape = cardShape,
                onClick = onItemClick,
                onQuickGrade = onQuickGrade
            )
        }
    }
}

/**
 * Klausuren-Screen im einheitlichen Design & Code-Stil des Vertretungsplan-Screens.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExamsScreen(
    modifier: Modifier = Modifier,
    isDesktop: Boolean = false,
    useMaterialYou: Boolean = false,
    externalAddTrigger: Int = 0,
    onAddExamClicked: (() -> Unit)? = null,
    onEditExamClicked: ((ExamItem) -> Unit)? = null
) {
    val allExams = ExamsRepository.exams
    var options by remember { mutableStateOf(loadEnumTabOrder("exam_tab_order", ExamFilter.entries)) }
    var showReorderTabsSheet by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val pagerState = rememberPagerState(
        initialPage = InfinitePagerHelper.initialVirtualPage(options.size),
        pageCount = { InfinitePagerHelper.virtualPageCount(options.size) }
    )
    val currentRealPage = InfinitePagerHelper.realIndex(pagerState.currentPage, options.size)
    val tabListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val pullToRefreshState = rememberPullToRefreshState()
    val snackbarHostState = remember { SnackbarHostState() }
    var isRefreshing by remember { mutableStateOf(false) }

    val draggingItemIds = remember { mutableStateMapOf<String, Boolean>() }
    val isAnyItemDragging = draggingItemIds.values.any { it }

    var editorTarget by remember { mutableStateOf<ExamItem?>(null) }
    var showCreateEditor by remember { mutableStateOf(false) }
    var gradeDialogExam by remember { mutableStateOf<ExamItem?>(null) }
    var deleteDialogExam by remember { mutableStateOf<ExamItem?>(null) }
    var celebrationEvent by remember { mutableStateOf<ExamCelebrationEvent?>(null) }
    var celebrationCounter by remember { mutableLongStateOf(1L) }
    var gradeEffectExamId by remember { mutableStateOf<String?>(null) }
    var gradeEffectSentiment by remember { mutableStateOf<GradeSentiment?>(null) }
    var gradeEffectCounter by remember { mutableLongStateOf(0L) }

    val triggerGradeEffect: (String, String) -> Unit = { examId, enteredGrade ->
        gradeEffectExamId = examId
        gradeEffectSentiment = evaluateGradeSentiment(enteredGrade)
        gradeEffectCounter++
        if (currentRealPage == options.indexOf(ExamFilter.ALL)) {
            val targetIdx = options.indexOf(ExamFilter.GRADED_OR_PAST)
            if (targetIdx >= 0) {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(
                        InfinitePagerHelper.nearestVirtualTarget(
                            pagerState.currentPage,
                            targetIdx,
                            options.size
                        )
                    )
                }
            }
        }
    }

    LaunchedEffect(allExams.toList()) {
        if (celebrationEvent == null) {
            val todayIso = getTodayDate().toIsoString()
            val survived = consumeNewlySurvivedExamEvent(
                exams = allExams,
                todayIso = todayIso,
                eventId = celebrationCounter++
            )
            if (survived != null) {
                celebrationEvent = survived
            }
        }
    }

    LaunchedEffect(externalAddTrigger) {
        if (externalAddTrigger > 0) {
            showCreateEditor = true
        }
    }

    // Scrollt die Tab-Leiste automatisch mit, wenn zwischen den Tabs geswiped wird
    LaunchedEffect(currentRealPage) {
        draggingItemIds.clear()
        tabListState.animateScrollToItem(currentRealPage)
    }

    val onRefresh: () -> Unit = {
        coroutineScope.launch {
            isRefreshing = true
            if (!PlatformNetworkMonitor.isOnline.value) {
                AppSnackbarManager.showOfflineActionMessage("Aktualisierung der Klausurtermine")
                isRefreshing = false
            } else {
                val ok = ExamsRepository.syncWithServer()
                isRefreshing = false
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = if (ok) "Klausurtermine aktualisiert" else "Aktualisierung fehlgeschlagen",
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // --- 1. BUTTON GROUP IN EINER REIHE (mit Reorder-Animation wie im Vertretungsplan) ---
            val todayIsoForTabs = remember { getTodayDate().toIsoString() }
            LazyRow(
                state = tabListState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(
                    items = options,
                    key = { _, filter -> filter.name }
                ) { index, filter ->
                    val count = when (filter) {
                        ExamFilter.ALL -> allExams.count {
                            !it.isArchived && it.grade.isBlank() && (it.date.isBlank() || it.date >= todayIsoForTabs)
                        }
                        ExamFilter.GRADED_OR_PAST -> allExams.count {
                            !it.isArchived && (it.grade.isNotBlank() || (it.date.isNotBlank() && it.date < todayIsoForTabs))
                        }
                        ExamFilter.ARCHIVED -> allExams.count { it.isArchived }
                    }
                    val tabInteractionSource = remember(filter) { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .wrapContentSize()
                            .animateItem(
                                placementSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                    ) {
                        ToggleButton(
                            interactionSource = tabInteractionSource,
                            checked = currentRealPage == index,
                            onCheckedChange = {},
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            modifier = Modifier.handCursor(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = filter.label,
                                    softWrap = false
                                )
                                if (count > 0) {
                                    TabCountBadge(
                                        count = count,
                                        isSelected = currentRealPage == index
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .combinedClickable(
                                    interactionSource = tabInteractionSource,
                                    indication = null,
                                    onClick = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(
                                                InfinitePagerHelper.nearestVirtualTarget(
                                                    pagerState.currentPage,
                                                    index,
                                                    options.size
                                                )
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showReorderTabsSheet = true
                                    }
                                )
                                .semantics { role = Role.RadioButton }
                        )
                    }
                }
            }

            // --- 2. PULL TO REFRESH & HORIZONTAL PAGER ---
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = pullToRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !isAnyItemDragging
                ) { virtualPage ->
                    val page = InfinitePagerHelper.realIndex(virtualPage, options.size)
                    val pageFilter = options[page]
                    val todayIso = getTodayDate().toIsoString()

                    val examsForTab = remember(allExams.toList(), pageFilter, todayIso) {
                        when (pageFilter) {
                            ExamFilter.ALL -> allExams.filter {
                                !it.isArchived && it.grade.isBlank() && (it.date.isBlank() || it.date >= todayIso)
                            }
                            ExamFilter.GRADED_OR_PAST -> allExams.filter {
                                !it.isArchived && (it.grade.isNotBlank() || (it.date.isNotBlank() && it.date < todayIso))
                            }
                            ExamFilter.ARCHIVED -> allExams.filter { it.isArchived }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                start = if (isDesktop) 28.dp else 10.dp,
                                end = if (isDesktop) 28.dp else 10.dp,
                                top = 12.dp,
                                bottom = 96.dp
                            )
                    ) {
                        if (examsForTab.isEmpty()) {
                            LaunchedEffect(Unit) {
                                draggingItemIds.clear()
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                shape = RoundedCornerShape(28.dp),
                                colors = CardDefaults.cardColors(containerColor = screenCardContainerColor()),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = pageFilter.label,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Start
                                        )
                                    }

                                    val (emptyGraphic, emptyTitle, emptySubtitle) = when (pageFilter) {
                                        ExamFilter.ALL -> Triple(
                                            Res.drawable.klausuren_andere,
                                            "Keine anstehenden Klausuren",
                                            "Anstehende eigene Termine sowie\noffizielle Klassenarbeiten erscheinen\nübersichtlich hier."
                                        )
                                        ExamFilter.GRADED_OR_PAST -> Triple(
                                            Res.drawable.klausuren_alle,
                                            "Keine vergangenen Klausuren",
                                            "Geschriebene oder bereits benotete\nKlausuren findest du später\ngesammelt in diesem Bereich."
                                        )
                                        ExamFilter.ARCHIVED -> Triple(
                                            Res.drawable.klausuren_archiv,
                                            "Keine archivierten Klausuren",
                                            "Vergangene Klausuren, die du per Wischgeste\narchivierst, werden hier gesammelt."
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(20.dp))
                                    Image(
                                        painter = painterResource(emptyGraphic),
                                        contentDescription = emptyTitle,
                                        modifier = Modifier
                                            .size(236.dp)
                                            .padding(16.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                    Spacer(modifier = Modifier.height(38.dp))
                                    Text(
                                        text = emptyTitle,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Text(
                                        text = emptySubtitle,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Normal,
                                        lineHeight = 22.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Klausurtermine",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp),
                                textAlign = TextAlign.Start
                            )

                            Column(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                examsForTab.forEachIndexed { index, exam ->
                                    val cardShape = when {
                                        examsForTab.size == 1 -> RoundedCornerShape(20.dp)
                                        index == 0 -> RoundedCornerShape(
                                            topStart = 20.dp,
                                            topEnd = 20.dp,
                                            bottomStart = 5.dp,
                                            bottomEnd = 5.dp
                                        )
                                        index == examsForTab.lastIndex -> RoundedCornerShape(
                                            topStart = 5.dp,
                                            topEnd = 5.dp,
                                            bottomStart = 20.dp,
                                            bottomEnd = 20.dp
                                        )
                                        else -> RoundedCornerShape(5.dp)
                                    }

                                    key(exam.id) {
                                        val hasGradeEffect = gradeEffectExamId == exam.id
                                        val isFinished = exam.grade.isNotBlank() || (exam.date.isNotBlank() && exam.date < todayIso)
                                        SwipeableExamItem(
                                            exam = exam,
                                            cardShape = cardShape,
                                            allowArchive = pageFilter == ExamFilter.GRADED_OR_PAST || isFinished,
                                            gradeEffectSentiment = if (hasGradeEffect) gradeEffectSentiment else null,
                                            gradeEffectTriggerKey = if (hasGradeEffect) gradeEffectCounter else 0L,
                                            onGradeEffectFinished = {
                                                if (gradeEffectExamId == exam.id) {
                                                    gradeEffectExamId = null
                                                    gradeEffectSentiment = null
                                                }
                                            },
                                            onDragActiveChange = { dragging ->
                                                if (dragging) draggingItemIds[exam.id] = true else draggingItemIds.remove(exam.id)
                                            },
                                            onRequestDelete = { target -> deleteDialogExam = target },
                                            onRequestArchive = { target ->
                                                ExamsRepository.archiveExam(target.id, archived = true)
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    val res = snackbarHostState.showSnackbar(
                                                        message = "Klausurtermin archiviert",
                                                        actionLabel = "Rückgängig",
                                                        duration = SnackbarDuration.Short
                                                    )
                                                    if (res == SnackbarResult.ActionPerformed) {
                                                        ExamsRepository.archiveExam(target.id, archived = false)
                                                    }
                                                }
                                            },
                                            onRequestUnarchive = { target ->
                                                ExamsRepository.archiveExam(target.id, archived = false)
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    val res = snackbarHostState.showSnackbar(
                                                        message = "Aus Archiv wiederhergestellt",
                                                        actionLabel = "Rückgängig",
                                                        duration = SnackbarDuration.Short
                                                    )
                                                    if (res == SnackbarResult.ActionPerformed) {
                                                        ExamsRepository.archiveExam(target.id, archived = true)
                                                    }
                                                }
                                            },
                                            onItemClick = {
                                                if (onEditExamClicked != null) {
                                                    onEditExamClicked(exam)
                                                } else {
                                                    editorTarget = exam
                                                }
                                            },
                                            onQuickGrade = {
                                                val d = ExamsRepository.daysUntilExam(exam.date)
                                                if (d != null && d < 0) {
                                                    gradeDialogExam = exam
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(end = 84.dp)
        )

        FloatingActionButton(
            onClick = {
                if (onAddExamClicked != null) {
                    onAddExamClicked()
                } else {
                    showCreateEditor = true
                }
            },
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .handCursor()
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_add),
                contentDescription = "Klausur eintragen",
                modifier = Modifier.size(26.dp)
            )
        }

        ExamCelebrationOverlay(
            event = celebrationEvent,
            onFinished = { celebrationEvent = null }
        )
    }

    if (showCreateEditor) {
        ExamEditorModal(
            existingExam = null,
            isDesktop = isDesktop,
            onDismiss = { showCreateEditor = false },
            onSaved = {
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("Klausurtermin eingetragen", duration = SnackbarDuration.Short)
                }
            }
        )
    }

    if (editorTarget != null) {
        val currentExam = allExams.find { it.id == editorTarget!!.id } ?: editorTarget!!
        ExamDetailBottomSheet(
            exam = currentExam,
            useMaterialYou = useMaterialYou,
            onDismissRequest = { editorTarget = null },
            onUpdateExam = { updated ->
                ExamsRepository.updateExam(updated)
            },
            onDeleteExam = { examId ->
                ExamsRepository.deleteExam(examId)
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("Klausurtermin gelöscht", duration = SnackbarDuration.Short)
                }
            },
            onGradeCommitted = { enteredGrade ->
                triggerGradeEffect(currentExam.id, enteredGrade)
            }
        )
    }

    if (gradeDialogExam != null) {
        val target = gradeDialogExam!!
        var gradeInput by remember(target.id) { mutableStateOf(target.grade) }
        AlertDialog(
            onDismissRequest = { gradeDialogExam = null },
            title = { Text("Note eintragen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${target.subject.ifBlank { "Klausur" }} – ${target.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = gradeInput,
                        onValueChange = { gradeInput = it },
                        label = { Text("Note / Punkte") },
                        placeholder = { Text("z. B. 2+, 1,7 oder 13 Pkt.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = gradeInput.trim()
                        val changed = trimmed != target.grade.trim()
                        ExamsRepository.updateGrade(target.id, trimmed)
                        gradeDialogExam = null
                        if (changed && trimmed.isNotBlank()) {
                            triggerGradeEffect(target.id, trimmed)
                        }
                    }
                ) {
                    Text("Speichern")
                }
            },
            dismissButton = {
                TextButton(onClick = { gradeDialogExam = null }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    if (deleteDialogExam != null) {
        val target = deleteDialogExam!!
        AlertDialog(
            onDismissRequest = { deleteDialogExam = null },
            title = {
                Text(
                    text = "Klausurtermin löschen?",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = getQuicksandFontFamily(),
                        fontWeight = FontWeight.Bold
                    )
                )
            },
            text = {
                Text(
                    text = "Möchtest du „${target.subject.ifBlank { "Klausur" }} – ${target.title}“ wirklich unwiderruflich löschen?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        ExamsRepository.deleteExam(target.id)
                        deleteDialogExam = null
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar("Klausurtermin gelöscht", duration = SnackbarDuration.Short)
                        }
                    }
                ) {
                    Text(
                        text = "Löschen",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogExam = null }) {
                    Text(
                        text = "Abbrechen",
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        )
    }

    if (showReorderTabsSheet) {
        ReorderTabsBottomSheet(
            currentOrder = options,
            tabKey = { it.name },
            tabLabel = { it.label },
            onOrderChanged = { newOrder ->
                val currentFilter = options.getOrNull(currentRealPage)
                options = newOrder
                saveEnumTabOrder("exam_tab_order", newOrder)
                if (currentFilter != null) {
                    val newIndex = newOrder.indexOf(currentFilter)
                    if (newIndex >= 0) {
                        coroutineScope.launch {
                            pagerState.scrollToPage(
                                InfinitePagerHelper.nearestVirtualTarget(
                                    pagerState.currentPage,
                                    newIndex,
                                    newOrder.size
                                )
                            )
                        }
                    }
                }
            },
            onDismissRequest = { showReorderTabsSheet = false },
            onSelectTab = { selectedTab ->
                showReorderTabsSheet = false
                val targetIndex = options.indexOf(selectedTab)
                if (targetIndex >= 0) {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage(
                            InfinitePagerHelper.nearestVirtualTarget(
                                pagerState.currentPage,
                                targetIndex,
                                options.size
                            )
                        )
                    }
                }
            },
            useMaterialYou = useMaterialYou
        )
    }
}

@Composable
private fun ExamItemCard(
    exam: ExamItem,
    shape: Shape = RoundedCornerShape(28.dp),
    onClick: () -> Unit,
    onQuickGrade: () -> Unit
) {
    val daysLeft = remember(exam.date) { ExamsRepository.daysUntilExam(exam.date) }
    val countdownLabel = remember(exam.date) { ExamsRepository.formatCountdownLabel(exam.date) }
    val dateLabel = remember(exam.date) { ExamsRepository.formatShortDate(exam.date) }
    val isUrgent = daysLeft != null && daysLeft in 0..1
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .handCursor()
            .clickable { onClick() },
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = screenCardContainerColor()
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
                // Zeile 1: Kopfzeile (Klasse - Fach) & Countdown-Badge oben rechts (wie im Stundenplan)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val headerTitle = buildString {
                        if (exam.targetClass.isNotBlank()) {
                            append("${exam.targetClass} - ")
                        }
                        append(exam.subject.ifBlank { exam.title })
                    }
                    Text(
                        text = headerTitle,
                        fontFamily = getQuicksandFontFamily(),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Normal,
                        color = primaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                Spacer(modifier = Modifier.width(8.dp))

                if (exam.grade.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f),
                        modifier = Modifier
                            .handCursor()
                            .clickable { onQuickGrade() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_school),
                                contentDescription = "Note ${exam.grade}",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Note: ${exam.grade.trim()}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                } else {
                    val badgeBg = if (isUrgent) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                    }
                    val badgeTint = if (isUrgent) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = badgeBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_event_upcoming),
                                contentDescription = countdownLabel,
                                tint = badgeTint,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = countdownLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = badgeTint
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Zeile 2: Thema / Details
            val detailsText = when {
                exam.description.isNotBlank() -> exam.description
                exam.subject.isNotBlank() && exam.title.isNotBlank() -> exam.title
                else -> exam.title
            }
            Text(
                text = detailsText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                color = primaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Zeile 3: Datum, Uhrzeit, Raum & Note links, Stern-Button rechts
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val metaText = buildString {
                        append(dateLabel.ifBlank { "Kein Datum" })
                        if (exam.time.isNotBlank()) append(" • ${exam.time}")
                        if (exam.room.isNotBlank()) append(" • Raum ${exam.room}")
                    }
                    Text(
                        text = metaText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        color = secondaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }
    }
}
