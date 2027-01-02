package de.kjltowinkler.msapp.ui.timetable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.AppSnackbarManager
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.timetable.TeacherInfo
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay
import de.kjltowinkler.msapp.theme.ExpressiveShapes
import de.kjltowinkler.msapp.theme.FigmaLinkGreen
import de.kjltowinkler.msapp.theme.FigmaPrimaryDark
import de.kjltowinkler.msapp.theme.expressivePressScale
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimetableScreen(
    modifier: Modifier = Modifier,
    useMaterialYou: Boolean = true,
    onAddTaskForSubject: ((String) -> Unit)? = null,
    onNavigateToSubstitution: ((de.kjltowinkler.msapp.data.substitution.SubstitutionEntry) -> Unit)? = null
) {
    val coroutineScope = rememberCoroutineScope()
    var substitutions by remember {
        mutableStateOf(de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.getInitialOrCachedEntries())
    }
    LaunchedEffect(Unit) {
        substitutions = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.loadSubstitutions()
    }
    val days = TimetableDay.entries
    val initialDay = remember { getInitialTimetableDay() }
    val initialPageIndex = remember(initialDay) { days.indexOf(initialDay).coerceAtLeast(0) }
    val pagerState = rememberPagerState(
        initialPage = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.initialVirtualPage(days.size, initialPageIndex),
        pageCount = { de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.virtualPageCount(days.size) }
    )
    val currentRealPage = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.realIndex(pagerState.currentPage, days.size)

    val density = androidx.compose.ui.platform.LocalDensity.current
    val estimatedScrollPx = remember(initialPageIndex) {
        with(density) { (92.dp * initialPageIndex).roundToPx() }
    }
    val tabScrollState = rememberScrollState(initial = estimatedScrollPx)
    var rowViewportWidth by remember { mutableIntStateOf(0) }
    val buttonWidths = remember { mutableStateMapOf<Int, Int>() }
    var hasInitialCentered by remember { mutableStateOf(false) }

    fun calculateTargetScroll(targetIndex: Int): Int {
        if (rowViewportWidth <= 0 || buttonWidths.isEmpty()) return 0
        val spacePx = with(density) { ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx() }
        var offset = 0
        for (i in 0 until targetIndex) {
            offset += (buttonWidths[i] ?: 0) + spacePx
        }
        val currentWidth = buttonWidths[targetIndex] ?: 0
        val buttonCenter = offset + currentWidth / 2
        val targetScroll = buttonCenter - (rowViewportWidth / 2)
        return targetScroll.coerceIn(0, tabScrollState.maxValue)
    }

    val listStates = List(days.size) { index ->
        key(index) {
            rememberLazyListState()
        }
    }

    var isRefreshing by remember { mutableStateOf(false) }

    val triggerRefresh: () -> Unit = {
        if (!isRefreshing) {
            isRefreshing = true
            coroutineScope.launch {
                if (!PlatformNetworkMonitor.isOnline.value) {
                    AppSnackbarManager.showOfflineActionMessage("Stundenplan-Aktualisierung")
                }
                try {
                    val minTimeJob = async { delay(400) }
                    de.kjltowinkler.msapp.data.timetable.TimetableSyncManager.checkForUpdates(
                        forceRefresh = true,
                        notifyIfChanged = false
                    )
                    TimetableRepository.loadFromServer()
                    minTimeJob.await()
                } finally {
                    isRefreshing = false
                }
            }
        }
    }

    // Sheet-States
    var selectedTeacherInfo by remember { mutableStateOf<TeacherInfo?>(null) }
    var selectedLessonForDetail by remember { mutableStateOf<TimetableLesson?>(null) }

    // Automatisch zum ausgewählten Button scrollen und diesen mittig zentrieren
    LaunchedEffect(currentRealPage, buttonWidths.size, rowViewportWidth, tabScrollState.maxValue) {
        if (buttonWidths.size >= days.size && rowViewportWidth > 0 && tabScrollState.maxValue > 0) {
            val targetScroll = calculateTargetScroll(currentRealPage)
            if (!hasInitialCentered) {
                hasInitialCentered = true
                tabScrollState.scrollTo(targetScroll)
            } else {
                tabScrollState.animateScrollTo(targetScroll)
            }
        }
    }

    LaunchedEffect(Unit) {
        TimetableRepository.loadFromServer()
        launch {
            de.kjltowinkler.msapp.data.timetable.TimetableSyncManager.timetableUpdatedEvents.collect {
                substitutions = de.kjltowinkler.msapp.data.substitution.SubstitutionRepository.loadSubstitutions()
            }
        }
    }

    val teacherLinkColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        FigmaLinkGreen
    }

    val dividerColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    } else {
        Color(0xFF2C352E)
    }

    val isInitialLoading by remember {
        derivedStateOf {
            !TimetableRepository.isLoaded && TimetableDay.entries.all { TimetableRepository.getLessonsForDay(it).isEmpty() }
        }
    }

    if (isInitialLoading) {
        de.kjltowinkler.msapp.ui.components.AppLoadingView(modifier = modifier.fillMaxSize())
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
            // --- 1. DASSELBE TAB-SYSTEM WIE IM VERTRETUNGSPLAN SCREEN (Connected Button Group) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { rowViewportWidth = it.width }
                    .horizontalScroll(tabScrollState)
                    .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                verticalAlignment = Alignment.CenterVertically
            ) {
                days.forEachIndexed { index, day ->
                    ToggleButton(
                        checked = currentRealPage == index,
                        onCheckedChange = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(
                                    de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.nearestVirtualTarget(
                                        pagerState.currentPage,
                                        index,
                                        days.size
                                    )
                                )
                            }
                        },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            days.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier
                            .onSizeChanged { buttonWidths[index] = it.width }
                            .handCursor()
                            .semantics { role = Role.RadioButton },
                    ) {
                        Text(
                            text = day.displayName,
                            softWrap = false
                        )
                    }
                }
            }

            // --- 2. HORIZONTAL PAGER FÜR WOCHENTAGE MIT PRO-SEITE PULL-TO-REFRESH ---
            val blockPullToRefreshWhileSwiping = remember(pagerState) {
                object : NestedScrollConnection {
                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource
                    ): Offset {
                        return if (pagerState.isScrollInProgress && available.y > 0f) {
                            Offset(0f, available.y)
                        } else {
                            Offset.Zero
                        }
                    }

                    override suspend fun onPostFling(
                        consumed: Velocity,
                        available: Velocity
                    ): Velocity {
                        return if (pagerState.isScrollInProgress && available.y > 0f) {
                            Velocity(0f, available.y)
                        } else {
                            Velocity.Zero
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                beyondViewportPageCount = 1
            ) { virtualPage ->
                val page = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.realIndex(virtualPage, days.size)
                val day = days[page]
                val lessons = TimetableRepository.getLessonsForDay(day)
                val pagePullToRefreshState = rememberPullToRefreshState()

                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = triggerRefresh,
                    state = pagePullToRefreshState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.LoadingIndicator(
                            state = pagePullToRefreshState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                ) {
                    if (lessons.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(blockPullToRefreshWhileSwiping)
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(),
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Kein Unterricht für ${day.displayName} eingetragen",
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        val listState = listStates.getOrElse(page) { rememberLazyListState() }
                        val lessonGroups = remember(lessons) {
                            buildList<List<TimetableLesson>> {
                                var i = 0
                                while (i < lessons.size) {
                                    val current = lessons[i]
                                    val next = lessons.getOrNull(i + 1)
                                    val isDoubleLesson = next != null &&
                                        next.periodNumber == current.periodNumber + 1 &&
                                        TimetableRepository.resolveSubjectName(current.subject)
                                            .equals(TimetableRepository.resolveSubjectName(next.subject), ignoreCase = true) &&
                                        current.teacherCode.equals(next.teacherCode, ignoreCase = true) &&
                                        current.breakLabel?.contains("20") != true
                                    if (isDoubleLesson && next != null) {
                                        add(listOf(current, next))
                                        i += 2
                                    } else {
                                        add(listOf(current))
                                        i += 1
                                    }
                                }
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(blockPullToRefreshWhileSwiping)
                                .padding(horizontal = 14.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)
                        ) {
                            itemsIndexed(
                                items = lessonGroups,
                                key = { _, group -> group.first().id }
                            ) { groupIndex, group ->
                                val lastLessonInGroup = group.last()
                                if (group.size == 2) {
                                    val firstLesson = group[0]
                                    val secondLesson = group[1]
                                    val firstSub = remember(firstLesson, substitutions, day) {
                                        TimetableRepository.findMatchingSubstitution(day, firstLesson, substitutions)
                                    }
                                    val secondSub = remember(secondLesson, substitutions, day) {
                                        TimetableRepository.findMatchingSubstitution(day, secondLesson, substitutions)
                                    }
                                    TimetableDoubleLessonCard(
                                        firstLesson = firstLesson,
                                        secondLesson = secondLesson,
                                        teacherLinkColor = teacherLinkColor,
                                        dividerColor = dividerColor,
                                        firstSubstitution = firstSub,
                                        secondSubstitution = secondSub,
                                        onLessonClick = { selectedLessonForDetail = it },
                                        onTeacherClick = { code ->
                                            selectedTeacherInfo = TimetableRepository.getTeacherInfo(code)
                                        },
                                        onSubstitutionClick = { entry ->
                                            if (onNavigateToSubstitution != null) {
                                                onNavigateToSubstitution(entry)
                                            } else {
                                                de.kjltowinkler.msapp.util.NavigationEvents.emit("substitution", entry.id)
                                            }
                                        }
                                    )
                                } else {
                                    val lesson = group.first()
                                    val matchingSubstitution = remember(lesson, substitutions, day) {
                                        TimetableRepository.findMatchingSubstitution(day, lesson, substitutions)
                                    }
                                    TimetableLessonCard(
                                        lesson = lesson,
                                        teacherLinkColor = teacherLinkColor,
                                        matchingSubstitution = matchingSubstitution,
                                        onCardClick = { selectedLessonForDetail = lesson },
                                        onTeacherClick = { code ->
                                            selectedTeacherInfo = TimetableRepository.getTeacherInfo(code)
                                        },
                                        onSubstitutionClick = { entry ->
                                            if (onNavigateToSubstitution != null) {
                                                onNavigateToSubstitution(entry)
                                            } else {
                                                de.kjltowinkler.msapp.util.NavigationEvents.emit("substitution", entry.id)
                                            }
                                        }
                                    )
                                }

                                // Trenner / Wechselpause zur nächsten Stunde (nur zwischen zwei Gruppen, nie nach der letzten Stunde)
                                if (groupIndex < lessonGroups.lastIndex) {
                                    if (!lastLessonInGroup.breakLabel.isNullOrBlank()) {
                                        TimetableBreakDivider(
                                            breakLabel = lastLessonInGroup.breakLabel,
                                            dividerColor = dividerColor,
                                            modifier = Modifier.padding(vertical = 12.dp)
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.height(12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    // --- 4. BOTTOM SHEETS ---
    selectedTeacherInfo?.let { teacher ->
        TeacherDetailBottomSheet(
            teacher = teacher,
            onDismissRequest = { selectedTeacherInfo = null },
            useMaterialYou = useMaterialYou
        )
    }

    selectedLessonForDetail?.let { lesson ->
        val currentDay = days[currentRealPage]
        val matchingSub = remember(lesson, substitutions, currentDay) {
            TimetableRepository.findMatchingSubstitution(currentDay, lesson, substitutions)
        }
        TimetableDetailBottomSheet(
            lesson = lesson,
            matchingSubstitution = matchingSub,
            onDismissRequest = { selectedLessonForDetail = null },
            onTeacherClick = { code ->
                selectedTeacherInfo = TimetableRepository.getTeacherInfo(code)
            },
            onAddTaskForSubject = { subjectName ->
                onAddTaskForSubject?.invoke(subjectName)
            },
            onNavigateToSubstitution = { entry ->
                selectedLessonForDetail = null
                if (onNavigateToSubstitution != null) {
                    onNavigateToSubstitution(entry)
                } else {
                    de.kjltowinkler.msapp.util.NavigationEvents.emit("substitution", entry.id)
                }
            },
            useMaterialYou = useMaterialYou
        )
    }
}

@Composable
fun TimetableLessonCard(
    lesson: TimetableLesson,
    teacherLinkColor: Color,
    onCardClick: () -> Unit,
    onTeacherClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    matchingSubstitution: de.kjltowinkler.msapp.data.substitution.SubstitutionEntry? = null,
    onSubstitutionClick: ((de.kjltowinkler.msapp.data.substitution.SubstitutionEntry) -> Unit)? = null
) {
    val resolvedSubject = remember(lesson.subject) { TimetableRepository.resolveSubjectName(lesson.subject) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .expressivePressScale(0.98f)
            .clip(ExpressiveShapes.sectionContainer)
            .handCursor()
            .clickable(onClick = onCardClick),
        shape = ExpressiveShapes.sectionContainer,
        colors = CardDefaults.cardColors(
            containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        TimetableLessonBlock(
            lesson = lesson,
            resolvedSubject = resolvedSubject,
            teacherLinkColor = teacherLinkColor,
            matchingSubstitution = matchingSubstitution,
            onTeacherClick = onTeacherClick,
            onSubstitutionClick = onSubstitutionClick
        )
    }
}

@Composable
fun TimetableDoubleLessonCard(
    firstLesson: TimetableLesson,
    secondLesson: TimetableLesson,
    teacherLinkColor: Color,
    dividerColor: Color,
    onLessonClick: (TimetableLesson) -> Unit,
    onTeacherClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    firstSubstitution: de.kjltowinkler.msapp.data.substitution.SubstitutionEntry? = null,
    secondSubstitution: de.kjltowinkler.msapp.data.substitution.SubstitutionEntry? = null,
    onSubstitutionClick: ((de.kjltowinkler.msapp.data.substitution.SubstitutionEntry) -> Unit)? = null
) {
    val resolvedSubject = remember(firstLesson.subject) { TimetableRepository.resolveSubjectName(firstLesson.subject) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(de.kjltowinkler.msapp.theme.ExpressiveShapes.sectionContainer),
        shape = de.kjltowinkler.msapp.theme.ExpressiveShapes.sectionContainer,
        colors = CardDefaults.cardColors(
            containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .handCursor()
                    .clickable { onLessonClick(firstLesson) }
            ) {
                TimetableLessonBlock(
                    lesson = firstLesson,
                    resolvedSubject = resolvedSubject,
                    teacherLinkColor = teacherLinkColor,
                    matchingSubstitution = firstSubstitution,
                    onTeacherClick = onTeacherClick,
                    onSubstitutionClick = onSubstitutionClick
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp),
                color = dividerColor,
                thickness = 1.dp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .handCursor()
                    .clickable { onLessonClick(secondLesson) }
            ) {
                TimetableLessonBlock(
                    lesson = secondLesson,
                    resolvedSubject = resolvedSubject,
                    teacherLinkColor = teacherLinkColor,
                    matchingSubstitution = secondSubstitution,
                    onTeacherClick = onTeacherClick,
                    onSubstitutionClick = onSubstitutionClick
                )
            }
        }
    }
}

@Composable
private fun TimetableLessonBlock(
    lesson: TimetableLesson,
    resolvedSubject: String,
    teacherLinkColor: Color,
    matchingSubstitution: de.kjltowinkler.msapp.data.substitution.SubstitutionEntry?,
    onTeacherClick: (String) -> Unit,
    onSubstitutionClick: ((de.kjltowinkler.msapp.data.substitution.SubstitutionEntry) -> Unit)?
) {
    val isCancellation = matchingSubstitution?.type?.equals("Entfall", ignoreCase = true) == true
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val effectiveErrorColor = MaterialTheme.colorScheme.error
    val effectiveTeacherLinkColor = teacherLinkColor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        // Kopfzeile: "1. Stunde · 07:40 - 08:25" & ggf. Vertretungsplan-Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = "${lesson.periodNumber}. Stunde",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        fontSize = 15.sp
                    )
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Normal,
                        color = secondaryTextColor,
                        fontSize = 14.sp
                    )
                )
                Text(
                    text = lesson.timeRange,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Normal,
                        color = secondaryTextColor,
                        fontSize = 14.sp
                    )
                )
            }

            if (matchingSubstitution != null) {
                val badgeBg = if (isCancellation) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                }
                val badgeTint = if (isCancellation) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                }

                Surface(
                    shape = de.kjltowinkler.msapp.theme.ExpressiveShapes.pill,
                    color = badgeBg,
                    modifier = Modifier
                        .handCursor()
                        .clickable {
                            onSubstitutionClick?.invoke(matchingSubstitution)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_nav_event_note),
                            contentDescription = "Im Vertretungsplan anzeigen: ${matchingSubstitution.type}",
                            tint = badgeTint,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = matchingSubstitution.type,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeTint
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Fachname: "Deutsch", "Mathematik", ...
        Text(
            text = resolvedSubject,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                color = if (isCancellation) effectiveErrorColor else primaryTextColor,
                fontSize = 22.sp,
                textDecoration = if (isCancellation) TextDecoration.LineThrough else TextDecoration.None
            )
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Fußzeile: Ort & Lehrer (nicht bold)
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_location_on),
                contentDescription = null,
                tint = secondaryTextColor,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = lesson.room,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Normal,
                    color = secondaryTextColor,
                    fontSize = 14.sp
                )
            )

            Text(
                text = "  ·  ",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Normal,
                    color = secondaryTextColor,
                    fontSize = 14.sp
                )
            )

            Text(
                text = "Lehrer: ${lesson.teacherCode}",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = effectiveTeacherLinkColor,
                    textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.sp
                ),
                modifier = Modifier
                    .handCursor()
                    .clickable {
                        onTeacherClick(lesson.teacherCode)
                    }
            )
        }
    }
}

/**
 * Pausen-Trenner zwischen Unterrichtsstunden mit horizontalen Linien und Uhr-Icon
 * z. B. "--- (clock) 5 Min. Wechselpause ---"
 */
@Composable
fun TimetableBreakDivider(
    breakLabel: String,
    dividerColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = dividerColor,
            thickness = 1.dp
        )

        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_access_time),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = breakLabel,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal
                )
            )
        }

        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = dividerColor,
            thickness = 1.dp
        )
    }
}
