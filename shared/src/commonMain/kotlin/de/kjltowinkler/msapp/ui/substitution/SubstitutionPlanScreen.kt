package de.kjltowinkler.msapp.ui.substitution

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.runtime.saveable.rememberSaveable
import de.kjltowinkler.msapp.ui.components.handCursor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.substitution.SubstitutionRepository
import de.kjltowinkler.msapp.data.substitution.SubstitutionStateManager
import de.kjltowinkler.msapp.data.task.SimpleDate
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.theme.AppTheme
import de.kjltowinkler.msapp.ui.components.AppSwitch
import de.kjltowinkler.msapp.ui.components.AppSnackbarManager
import de.kjltowinkler.msapp.util.PlatformNetworkMonitor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

enum class SubstitutionFilter(val label: String, val hasStar: Boolean = false) {
    ALL("Alle"),
    MARKED("Markiert", hasStar = true),
    CANCELLATION("Entfall"),
    SUBSTITUTION("Vertretung"),
    RELOCATION("Verlegung")
}

@Composable
fun SwipeableSubstitutionItem(
    entry: SubstitutionEntry,
    cardShape: Shape,
    onDismissed: (SubstitutionEntry) -> Unit,
    onItemClick: () -> Unit,
    modifier: Modifier = Modifier,
    animateOnDismiss: Boolean = false,
    onDragActiveChange: ((Boolean) -> Unit)? = null,
    isHighlighted: Boolean = false
) {
    de.kjltowinkler.msapp.ui.components.SwipeRevealItem(
        itemKey = entry.id,
        backgroundColor = MaterialTheme.colorScheme.primaryContainer,
        iconPainter = painterResource(
            if (entry.isMarked) Res.drawable.ic_star_outline else Res.drawable.ic_star_filled
        ),
        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
        iconContentDescription = if (entry.isMarked) "Entmarkieren" else "Markieren",
        onAction = { onDismissed(entry) },
        animateOutOnAction = animateOnDismiss,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp),
        onDragActiveChange = onDragActiveChange
    ) {
        SubstitutionItemCard(
            entry = entry,
            shape = cardShape,
            onClick = onItemClick,
            onToggleMark = { toggled -> onDismissed(toggled) },
            modifier = Modifier.fillMaxWidth(),
            isHighlighted = isHighlighted
        )
    }
}

private fun parseSubstitutionPeriodRange(period: String): Pair<Int, Int>? {
    val nums = Regex("""\d+""").findAll(period).mapNotNull { it.value.toIntOrNull() }.toList()
    return when {
        nums.isEmpty() -> null
        nums.size == 1 -> nums[0] to nums[0]
        else -> nums[0] to nums[1]
    }
}

private fun isEntfallEntry(entry: SubstitutionEntry): Boolean {
    val t = entry.type.trim().lowercase()
    return t.contains("entfall") || t.contains("fällt aus") || t.contains("faellt aus")
}

private fun groupConsecutiveEntfallEntries(entries: List<SubstitutionEntry>): List<List<SubstitutionEntry>> {
    if (entries.isEmpty()) return emptyList()
    val groups = mutableListOf<MutableList<SubstitutionEntry>>()
    for (entry in entries) {
        val currentGroup = groups.lastOrNull()
        val prev = currentGroup?.lastOrNull()
        val prevRange = prev?.let { parseSubstitutionPeriodRange(it.period) }
        val currRange = parseSubstitutionPeriodRange(entry.period)
        val shouldMerge = prev != null &&
            isEntfallEntry(prev) &&
            isEntfallEntry(entry) &&
            prev.className.trim().equals(entry.className.trim(), ignoreCase = true) &&
            prevRange != null &&
            currRange != null &&
            currRange.first == prevRange.second + 1

        if (shouldMerge) {
            currentGroup.add(entry)
        } else {
            groups.add(mutableListOf(entry))
        }
    }
    return groups
}

@Composable
private fun SubstitutionDayEntriesList(
    entries: List<SubstitutionEntry>,
    animateOnDismiss: Boolean,
    activeHighlightId: String?,
    onDragActiveChange: (String, Boolean) -> Unit,
    onDismissed: (SubstitutionEntry) -> Unit,
    onItemClicked: (SubstitutionEntry) -> Unit
) {
    val groups = remember(entries) { groupConsecutiveEntfallEntries(entries) }
    groups.forEachIndexed { groupIndex, group ->
        val groupTopRadius = if (groups.size == 1 || groupIndex == 0) 20.dp else 5.dp
        val groupBottomRadius = if (groups.size == 1 || groupIndex == groups.lastIndex) 20.dp else 5.dp

        if (group.size == 1) {
            val entry = group.first()
            key(entry.id) {
                SwipeableSubstitutionItem(
                    entry = entry,
                    cardShape = RoundedCornerShape(
                        topStart = groupTopRadius,
                        topEnd = groupTopRadius,
                        bottomStart = groupBottomRadius,
                        bottomEnd = groupBottomRadius
                    ),
                    animateOnDismiss = animateOnDismiss,
                    onDragActiveChange = { dragging -> onDragActiveChange(entry.id, dragging) },
                    onDismissed = onDismissed,
                    onItemClick = { onItemClicked(entry) },
                    isHighlighted = entry.id == activeHighlightId
                )
            }
        } else {
            var draggedEntryIndex by remember(group.map { it.id }) { mutableStateOf<Int?>(null) }

            group.forEachIndexed { entryIndex, entry ->
                val isDragged = draggedEntryIndex == entryIndex
                val isAboveDragged = draggedEntryIndex == entryIndex + 1
                val isBelowDragged = draggedEntryIndex == entryIndex - 1

                val topRadius by animateDpAsState(
                    targetValue = when {
                        isDragged -> 20.dp
                        isBelowDragged -> 16.dp
                        entryIndex == 0 -> groupTopRadius
                        else -> 0.dp
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "EntfallGroupTopRadius"
                )
                val bottomRadius by animateDpAsState(
                    targetValue = when {
                        isDragged -> 20.dp
                        isAboveDragged -> 16.dp
                        entryIndex == group.lastIndex -> groupBottomRadius
                        else -> 0.dp
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "EntfallGroupBottomRadius"
                )
                val topGap by animateDpAsState(
                    targetValue = if (isDragged && entryIndex > 0) 8.dp else 0.dp,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "EntfallGroupTopGap"
                )
                val bottomGap by animateDpAsState(
                    targetValue = when {
                        entryIndex == group.lastIndex -> 3.dp
                        isDragged -> 8.dp
                        else -> 0.dp
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "EntfallGroupBottomGap"
                )
                val itemScale by animateFloatAsState(
                    targetValue = if (isDragged) 1.015f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "EntfallGroupScale"
                )

                key(entry.id) {
                    de.kjltowinkler.msapp.ui.components.SwipeRevealItem(
                        itemKey = entry.id,
                        backgroundColor = MaterialTheme.colorScheme.primaryContainer,
                        iconPainter = painterResource(
                            if (entry.isMarked) Res.drawable.ic_star_outline else Res.drawable.ic_star_filled
                        ),
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        iconContentDescription = if (entry.isMarked) "Entmarkieren" else "Markieren",
                        onAction = { onDismissed(entry) },
                        animateOutOnAction = animateOnDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = topGap, bottom = bottomGap)
                            .graphicsLayer {
                                scaleX = itemScale
                                scaleY = itemScale
                            },
                        onDragActiveChange = { dragging ->
                            draggedEntryIndex = if (dragging) {
                                entryIndex
                            } else if (draggedEntryIndex == entryIndex) {
                                null
                            } else {
                                draggedEntryIndex
                            }
                            onDragActiveChange(entry.id, dragging)
                        }
                    ) {
                        SubstitutionItemCard(
                            entry = entry,
                            shape = RoundedCornerShape(
                                topStart = topRadius,
                                topEnd = topRadius,
                                bottomStart = bottomRadius,
                                bottomEnd = bottomRadius
                            ),
                            onClick = { onItemClicked(entry) },
                            onToggleMark = onDismissed,
                            modifier = Modifier.fillMaxWidth(),
                            isHighlighted = entry.id == activeHighlightId,
                            showBottomDivider = entryIndex < group.lastIndex && !isDragged && !isAboveDragged
                        )
                    }
                }
            }
        }
    }
}


private fun formatDayHeader(dateIso: String, fallbackLabel: String, todayIso: String, tomorrowIso: String): String {
    val date = parseIsoDate(dateIso)
    val monthNames = listOf(
        "", "Januar", "Februar", "März", "April", "Mai", "Juni",
        "Juli", "August", "September", "Oktober", "November", "Dezember"
    )
    val weekdays = listOf("Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag")

    val baseLabel = if (date != null) {
        val w = weekdays.getOrElse(date.dayOfWeek) { "" }
        val m = monthNames.getOrElse(date.monthNumber) { "" }
        "$w, ${date.dayOfMonth}. $m"
    } else {
        fallbackLabel
    }

    return when (dateIso) {
        todayIso -> "Heute, $baseLabel"
        tomorrowIso -> "Morgen, $baseLabel"
        else -> baseLabel
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SubstitutionPlanScreen(
    modifier: Modifier = Modifier,
    dateText: String = remember { de.kjltowinkler.msapp.getCurrentFormattedDate() },
    useMaterialYou: Boolean = true,
    highlightEntryId: String? = null,
    onHighlightHandled: () -> Unit = {}
) {
    var options by remember { mutableStateOf(loadSubstitutionTabOrder()) }
    var showReorderTabsSheet by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val allTabIndex = remember(options) { options.indexOf(SubstitutionFilter.ALL).coerceAtLeast(0) }
    val pagerState = rememberPagerState(
        initialPage = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.initialVirtualPage(options.size) + allTabIndex,
        pageCount = { de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.virtualPageCount(options.size) }
    )
    val currentRealPage = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.realIndex(pagerState.currentPage, options.size)
    val tabListState = rememberLazyListState()

    var activeHighlightId by remember { mutableStateOf<String?>(null) }

    // State für den Umschalter (z.B. Kommende Tage / Heute) - persistent im Repository gespeichert
    val isUpcoming = SubstitutionRepository.isUpcomingFilter

    // IDs von Einträgen, die aktuell gewischt werden → Pager-Scrolling sperren
    val draggingItemIds = remember { mutableStateListOf<String>() }
    val isAnyItemDragging = draggingItemIds.isNotEmpty()

    val onItemDragActiveChange: (String, Boolean) -> Unit = remember {
        { id, dragging ->
            if (dragging) {
                if (!draggingItemIds.contains(id)) {
                    draggingItemIds.add(id)
                }
            } else {
                draggingItemIds.remove(id)
            }
        }
    }

    val initialEntries = remember { SubstitutionRepository.getInitialOrCachedEntries() }
    var allEntries by remember {
        mutableStateOf(
            initialEntries.map { entry ->
                entry.copy(
                    isNew = SubstitutionStateManager.isNew(entry.id),
                    isMarked = SubstitutionStateManager.isMarked(entry.id)
                )
            }
        )
    }
    var selectedEntryForDetails by remember { mutableStateOf<SubstitutionEntry?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    // Scrollt die Tab-Leiste nur dann nach, wenn die Tabs nicht alle gleichzeitig sichtbar sind.
    // Nutzt den tatsächlichen ScrollState.maxValue, damit Tab-Breitenunterschiede kein Problem sind.
    LaunchedEffect(currentRealPage) {
        draggingItemIds.clear()
        tabListState.animateScrollToItem(currentRealPage)
    }

    val today = remember { getTodayDate() }
    val todayIso = remember(today) { today.toIsoString() }
    val tomorrowIso = remember(today) { today.plusDays(1).toIsoString() }
    val dayAfterTomorrowIso = remember(today) { today.plusDays(2).toIsoString() }

    LaunchedEffect(highlightEntryId, allEntries) {
        if (!highlightEntryId.isNullOrBlank()) {
            activeHighlightId = highlightEntryId
            val target = allEntries.find { it.id == highlightEntryId }
            if (target != null) {
                if (target.date.isNotBlank() && target.date >= tomorrowIso) {
                    SubstitutionRepository.isUpcomingFilter = true
                } else if (target.date == todayIso || target.date.isBlank()) {
                    SubstitutionRepository.isUpcomingFilter = false
                }
                if (currentRealPage != allTabIndex) {
                    try {
                        pagerState.animateScrollToPage(
                            de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.nearestVirtualTarget(
                                pagerState.currentPage,
                                allTabIndex,
                                options.size
                            )
                        )
                    } catch (_: Throwable) {}
                }
            }
            delay(3800)
            activeHighlightId = null
            onHighlightHandled()
        }
    }

    var isInitialLoading by remember { mutableStateOf(allEntries.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    val pullToRefreshState = rememberPullToRefreshState()
    val onRefresh: () -> Unit = {
        isRefreshing = true
        coroutineScope.launch {
            if (!PlatformNetworkMonitor.isOnline.value) {
                AppSnackbarManager.showOfflineActionMessage("Aktualisierung des Vertretungsplans")
            }
            try {
                val minTimeJob = async { delay(400) }
                val loaded = SubstitutionRepository.loadSubstitutions(forceRefresh = true)
                de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.checkForUpdates(
                    forceRefresh = false,
                    notifyIfChanged = false
                )
                SubstitutionStateManager.initMarked(loaded)
                allEntries = loaded.filter { it.date.isBlank() || today.isDateInCurrentWeek(it.date) }.map { entry ->
                    entry.copy(
                        isNew = SubstitutionStateManager.isNew(entry.id),
                        isMarked = SubstitutionStateManager.isMarked(entry.id)
                    )
                }
                minTimeJob.await()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (allEntries.isEmpty()) {
            isInitialLoading = true
        }
        val loaded = SubstitutionRepository.loadSubstitutions()
        de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.initializeBaseline(loaded)
        SubstitutionStateManager.initMarked(loaded)
        allEntries = loaded.filter { it.date.isBlank() || today.isDateInCurrentWeek(it.date) }.map { entry ->
            entry.copy(
                isNew = SubstitutionStateManager.isNew(entry.id),
                isMarked = SubstitutionStateManager.isMarked(entry.id)
            )
        }
        isInitialLoading = false

        de.kjltowinkler.msapp.data.substitution.SubstitutionSyncManager.changeEvents.collect { diff ->
            val updated = SubstitutionRepository.getInitialOrCachedEntries()
            SubstitutionStateManager.initMarked(updated)
            allEntries = updated.filter { it.date.isBlank() || today.isDateInCurrentWeek(it.date) }.map { entry ->
                entry.copy(
                    isNew = SubstitutionStateManager.isNew(entry.id),
                    isMarked = SubstitutionStateManager.isMarked(entry.id)
                )
            }
            snackbarHostState.showSnackbar(
                message = diff.summary,
                duration = SnackbarDuration.Short
            )
        }
    }

    // Berechne die nächsten zwei Schultage (Montag bis Freitag):
    // - Wenn heute ein Schultag ist (Mo-Fr): Schultag 1 = Heute, Schultag 2 = Nächster Schultag (z.B. Morgen bzw. Montag bei Fr)
    // - Am Wochenende (Sa/So): Schultag 1 = Montag, Schultag 2 = Dienstag
    fun getNextSchoolDays(from: SimpleDate): Pair<SimpleDate, SimpleDate> {
        val days = mutableListOf<SimpleDate>()
        var cur = from
        while (days.size < 2) {
            if (cur.dayOfWeek in 1..5) {
                days.add(cur)
            }
            cur = cur.plusDays(1)
        }
        return days[0] to days[1]
    }

    val (schoolDay1, schoolDay2) = remember(today) { getNextSchoolDays(today) }
    val heuteDate = remember(schoolDay1) { schoolDay1.toIsoString() }
    val morgenDate = remember(schoolDay2) { schoolDay2.toIsoString() }




    val onItemDismissed: (SubstitutionEntry) -> Unit = { swipedEntry ->
        val previousMarkedState = swipedEntry.isMarked
        val newMarked = !previousMarkedState
        SubstitutionStateManager.setMarked(swipedEntry.id, newMarked)

        allEntries = allEntries.map {
            if (it.id == swipedEntry.id) it.copy(isMarked = newMarked) else it
        }

        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = if (newMarked) "Eintrag markiert" else "Markierung entfernt",
                actionLabel = "Rückgängig",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                SubstitutionStateManager.setMarked(swipedEntry.id, previousMarkedState)
                allEntries = allEntries.map {
                    if (it.id == swipedEntry.id) it.copy(isMarked = previousMarkedState) else it
                }
            }
        }
    }

    val onItemClicked: (SubstitutionEntry) -> Unit = { entry ->
        SubstitutionStateManager.markAsRead(entry.id)
        allEntries = allEntries.map {
            if (it.id == entry.id) it.copy(isNew = false) else it
        }
        selectedEntryForDetails = entry.copy(isNew = false)
    }

    fun getGroupedMarkedEntries(filtered: List<SubstitutionEntry>): Map<String, List<SubstitutionEntry>> {
        val monthNames = listOf(
            "Januar", "Februar", "März", "April", "Mai", "Juni",
            "Juli", "August", "September", "Oktober", "November", "Dezember"
        )

        fun extractMonthYear(entry: SubstitutionEntry): Pair<String, String> {
            val dateParts = entry.date.split("-")
            if (dateParts.size >= 2) {
                val year = dateParts[0]
                val monthInt = dateParts[1].toIntOrNull()
                if (monthInt != null && monthInt in 1..12) {
                    val sortKey = "$year-${dateParts[1]}"
                    val label = "${monthNames[monthInt - 1]} $year"
                    return sortKey to label
                }
            }

            for ((idx, name) in monthNames.withIndex()) {
                if (entry.dayLabel.contains(name, ignoreCase = true)) {
                    val monthNum = (idx + 1).toString().padStart(2, '0')
                    val year = if (dateParts.isNotEmpty() && dateParts[0].length == 4) dateParts[0] else "2026"
                    return "$year-$monthNum" to "$name $year"
                }
            }

            return "9999-99" to "Markierte Einträge"
        }

        return filtered
            .sortedByDescending { it.date.ifEmpty { it.id } }
            .groupBy { extractMonthYear(it).second }
    }

    if (isInitialLoading && allEntries.isEmpty()) {
        de.kjltowinkler.msapp.ui.components.AppLoadingView(modifier = modifier.fillMaxSize())
    } else {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.navigationBarsPadding()
                )
            },
            containerColor = Color.Transparent
        ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            // --- 1. BUTTON GROUP IN EINER REIHE (Oben fixiert, mit Reorder-Animation) ---
            val userClassForTabs = remember { de.kjltowinkler.msapp.data.backend.BackendApiClient.currentUser?.className ?: "09AR" }
            val currentWeekEntriesForTabs = remember(allEntries, today) {
                allEntries.filter { it.date.isBlank() || today.isDateInCurrentWeek(it.date) }
            }
            val courseFilteredForTabs = remember(currentWeekEntriesForTabs, userClassForTabs, de.kjltowinkler.msapp.data.courses.CourseRepository.courses.size) {
                currentWeekEntriesForTabs.filter {
                    de.kjltowinkler.msapp.data.courses.CourseRepository.isEntryRelevant(it, userClassForTabs)
                }
            }
            val switchFilteredForTabs = remember(courseFilteredForTabs, isUpcoming, heuteDate, morgenDate) {
                if (isUpcoming) {
                    courseFilteredForTabs.filter { it.date.isNotBlank() && it.date >= morgenDate }
                } else {
                    courseFilteredForTabs.filter { it.date == heuteDate || it.date.isBlank() }
                }
            }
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
                        SubstitutionFilter.ALL -> switchFilteredForTabs.size
                        SubstitutionFilter.MARKED -> currentWeekEntriesForTabs.count { it.isMarked }
                        SubstitutionFilter.CANCELLATION -> switchFilteredForTabs.count { it.type.equals("Entfall", ignoreCase = true) }
                        SubstitutionFilter.SUBSTITUTION -> switchFilteredForTabs.count { it.type.equals("Vertretung", ignoreCase = true) }
                        SubstitutionFilter.RELOCATION -> switchFilteredForTabs.count { it.type.equals("Verlegung", ignoreCase = true) }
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
                                if (filter.hasStar) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_star_filled),
                                        contentDescription = filter.label,
                                        modifier = Modifier.size(ToggleButtonDefaults.IconSize),
                                    )
                                } else {
                                    Text(
                                        text = filter.label,
                                        softWrap = false
                                    )
                                }
                                if (count > 0) {
                                    de.kjltowinkler.msapp.ui.components.TabCountBadge(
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
                                                de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.nearestVirtualTarget(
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
                    PullToRefreshDefaults.LoadingIndicator(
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
                    // Pager-Scrolling sperren, wenn der Nutzer gerade einen Eintrag wischt
                    userScrollEnabled = !isAnyItemDragging
                ) { virtualPage ->
                    val page = de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.realIndex(virtualPage, options.size)
                    val pageFilter = options[page]
                    val userClass = remember { de.kjltowinkler.msapp.data.backend.BackendApiClient.currentUser?.className ?: "09AR" }
                    val entriesForTab = remember(allEntries, pageFilter, de.kjltowinkler.msapp.data.courses.CourseRepository.courses.size) {
                        val currentWeekOnly = allEntries.filter { it.date.isBlank() || today.isDateInCurrentWeek(it.date) }
                        val courseFiltered = currentWeekOnly.filter {
                            de.kjltowinkler.msapp.data.courses.CourseRepository.isEntryRelevant(it, userClass)
                        }
                        when (pageFilter) {
                            SubstitutionFilter.ALL -> courseFiltered
                            SubstitutionFilter.MARKED -> currentWeekOnly.filter { it.isMarked }
                            SubstitutionFilter.CANCELLATION -> courseFiltered.filter { it.type.equals("Entfall", ignoreCase = true) }
                            SubstitutionFilter.SUBSTITUTION -> courseFiltered.filter { it.type.equals("Vertretung", ignoreCase = true) }
                            SubstitutionFilter.RELOCATION -> courseFiltered.filter { it.type.equals("Verlegung", ignoreCase = true) }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))

                        if (pageFilter == SubstitutionFilter.MARKED) {
                            val markedGroups = remember(entriesForTab) {
                                getGroupedMarkedEntries(entriesForTab)
                            }

                            if (entriesForTab.isEmpty()) {
                                LaunchedEffect(Unit) {
                                    draggingItemIds.clear()
                                }
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .wrapContentHeight(),
                                    shape = RoundedCornerShape(28.dp),
                                    colors = CardDefaults.cardColors(containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()),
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
                                                text = "Markierte Einträge",
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Start
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(20.dp))
                                        Image(
                                            painter = painterResource(Res.drawable.marked_substitutions_character),
                                            contentDescription = "Noch keine Markierungen",
                                            modifier = Modifier.size(236.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                        Spacer(modifier = Modifier.height(38.dp))
                                        Text(
                                            text = "Noch keine Markierungen",
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(14.dp))
                                        Text(
                                            text = "Wenn du einen Eintrag markierst,\nwird er dir hier angezeigt.",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Normal,
                                            lineHeight = 22.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(34.dp))
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    markedGroups.entries.forEach { (_, entriesForDay) ->
                                        Text(
                                            text = "Markierte Einträge",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, top = 6.dp, bottom = 10.dp),
                                            textAlign = TextAlign.Start
                                        )

                                        SubstitutionDayEntriesList(
                                            entries = entriesForDay,
                                            animateOnDismiss = true,
                                            activeHighlightId = activeHighlightId,
                                            onDragActiveChange = onItemDragActiveChange,
                                            onDismissed = onItemDismissed,
                                            onItemClicked = onItemClicked
                                        )

                                        Spacer(modifier = Modifier.height(14.dp))
                                    }
                                }
                            }
                        } else {
                            val targetDate = if (isUpcoming) morgenDate else heuteDate
                            val focusDayTitle = remember(targetDate, dateText, todayIso, tomorrowIso) {
                                formatDayHeader(targetDate, dateText, todayIso, tomorrowIso)
                            }

                            val focusEntries = remember(entriesForTab, targetDate, isUpcoming) {
                                entriesForTab.filter { (it.date == targetDate || (it.date.isBlank() && !isUpcoming)) && (it.date.isBlank() || today.isDateInCurrentWeek(it.date)) }
                            }

                            // Einträge für weitere kommende Schultage (z. B. nach morgen)
                            val upcomingOtherDays: List<Pair<String, List<SubstitutionEntry>>> = remember(entriesForTab, morgenDate, isUpcoming) {
                                if (isUpcoming) {
                                    entriesForTab
                                        .filter { it.date.isNotBlank() && it.date > morgenDate && today.isDateInCurrentWeek(it.date) }
                                        .groupBy { it.date }
                                        .toList()
                                        .sortedBy { it.first }
                                } else {
                                    emptyList()
                                }
                            }

                            val pastDays: List<Pair<String, List<SubstitutionEntry>>> = remember(entriesForTab, heuteDate) {
                                entriesForTab
                                    .filter { it.date.isNotBlank() && it.date < heuteDate && today.isDateInCurrentWeek(it.date) }
                                    .groupBy { it.date }
                                    .toList()
                                    .sortedByDescending { it.first }
                            }

                            // --- HAUPT-HEADER: Datum & Today/Upcoming Switch (Bleibt IMMER an exakt derselben Stelle) ---
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                AnimatedContent(
                                    targetState = focusDayTitle,
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(200))
                                    },
                                    label = "focusDayTitle",
                                    modifier = Modifier.weight(1f, fill = false).padding(end = 12.dp)
                                ) { title ->
                                    Text(
                                        text = title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Start,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }

                                AppSwitch(
                                    checked = isUpcoming,
                                    onCheckedChange = { SubstitutionRepository.isUpcomingFilter = it }
                                )
                            }

                            if (focusEntries.isEmpty() && pastDays.isEmpty() && upcomingOtherDays.isEmpty()) {

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .wrapContentHeight(),
                                    shape = RoundedCornerShape(28.dp),
                                    colors = CardDefaults.cardColors(containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 22.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        val emptyTitle = when (pageFilter) {
                                            SubstitutionFilter.ALL -> "Noch keine Vertretungen"
                                            SubstitutionFilter.CANCELLATION -> "Keine Unterrichtsausfälle"
                                            SubstitutionFilter.SUBSTITUTION -> "Keine Vertretungsstunden"
                                            SubstitutionFilter.RELOCATION -> "Keine Raumverlegungen"
                                            SubstitutionFilter.MARKED -> "Noch keine Markierungen"
                                        }

                                        val emptySubtitle = when (pageFilter) {
                                            SubstitutionFilter.ALL -> "Aktuell findet der gesamte\nUnterricht nach regulärem\nStundenplan statt."
                                            SubstitutionFilter.CANCELLATION -> "Für die gewählte Woche liegen\nkeine Ausfallstunden vor."
                                            SubstitutionFilter.SUBSTITUTION -> "Aktuell müssen keine Stunden\nvertreten werden."
                                            SubstitutionFilter.RELOCATION -> "Alle Stunden finden in den regulär\nvorgesehenen Räumen statt."
                                            SubstitutionFilter.MARKED -> "Wenn du einen Eintrag markierst,\nwird er dir hier angezeigt."
                                        }

                                        val emptyGraphic = when (pageFilter) {
                                            SubstitutionFilter.ALL -> Res.drawable.substitution_plan_empty
                                            SubstitutionFilter.CANCELLATION -> Res.drawable.substitution_plan_entfall
                                            SubstitutionFilter.SUBSTITUTION -> Res.drawable.substitution_plan_vertretung
                                            SubstitutionFilter.RELOCATION -> Res.drawable.substitution_plan_verlegung
                                            SubstitutionFilter.MARKED -> Res.drawable.marked_substitutions_character
                                        }

                                        Spacer(modifier = Modifier.height(10.dp))

                                        Image(
                                            painter = painterResource(emptyGraphic),
                                            contentDescription = emptyTitle,
                                            modifier = Modifier.size(236.dp),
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

                                        val lastUpdated = SubstitutionRepository.lastUpdatedText
                                        if (lastUpdated.isNotBlank()) {
                                            val clean = lastUpdated.removePrefix("Letzte Aktualisierung:").trim()
                                            Text(
                                                text = "Letzte Aktualisierung: $clean",
                                                fontSize = 12.sp,
                                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 12.dp)
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(34.dp))
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (focusEntries.isEmpty()) {
                                        Card(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 4.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(18.dp),
                                            colors = CardDefaults.cardColors(containerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()),
                                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    painter = painterResource(Res.drawable.ic_check),
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                val emptyTargetDayText = when (targetDate) {
                                                    todayIso -> "heute"
                                                    tomorrowIso -> "morgen"
                                                    dayAfterTomorrowIso -> "übermorgen"
                                                    else -> {
                                                        val parsed = parseIsoDate(targetDate)
                                                        val weekdays = listOf("Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag")
                                                        if (parsed != null) weekdays.getOrElse(parsed.dayOfWeek) { targetDate } else "diesen Tag"
                                                    }
                                                }
                                                Text(
                                                    text = "Keine Einträge für $emptyTargetDayText",
                                                    fontSize = 14.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    } else {
                                        SubstitutionDayEntriesList(
                                            entries = focusEntries,
                                            animateOnDismiss = false,
                                            activeHighlightId = activeHighlightId,
                                            onDragActiveChange = onItemDragActiveChange,
                                            onDismissed = onItemDismissed,
                                            onItemClicked = onItemClicked
                                        )
                                    }

                                    // --- 2. WEITERE KOMMENDE SCHULTAGE (wenn Switch auf Upcoming) ---
                                    if (upcomingOtherDays.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(16.dp))

                                        upcomingOtherDays.forEach { (dayDate, entriesForDay) ->
                                            val dayHeader = formatDayHeader(dayDate, entriesForDay.firstOrNull()?.dayLabel ?: dayDate, todayIso, tomorrowIso)
                                            Text(
                                                text = dayHeader,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp),
                                                textAlign = TextAlign.Start
                                            )

                                            SubstitutionDayEntriesList(
                                                entries = entriesForDay,
                                                animateOnDismiss = false,
                                                activeHighlightId = activeHighlightId,
                                                onDragActiveChange = onItemDragActiveChange,
                                                onDismissed = onItemDismissed,
                                                onItemClicked = onItemClicked
                                            )

                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    // --- 3. VERGANGENE EINTRÄGE (Weiter unten) ---
                                    if (pastDays.isNotEmpty()) {

                                        Spacer(modifier = Modifier.height(16.dp))

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Vergangene Einträge",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            HorizontalDivider(
                                                modifier = Modifier.weight(1f),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                            )
                                        }

                                        pastDays.forEach { (dayDate, entriesForDay) ->
                                            val dayHeader = formatDayHeader(dayDate, entriesForDay.firstOrNull()?.dayLabel ?: dayDate, todayIso, tomorrowIso)
                                            Text(
                                                text = dayHeader,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp),
                                                textAlign = TextAlign.Start
                                            )

                                            SubstitutionDayEntriesList(
                                                entries = entriesForDay,
                                                animateOnDismiss = false,
                                                activeHighlightId = activeHighlightId,
                                                onDragActiveChange = onItemDragActiveChange,
                                                onDismissed = onItemDismissed,
                                                onItemClicked = onItemClicked
                                            )

                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    // Hinweis zur letzten Aktualisierung (aus dem Schulportal Hessen)
                                    val lastUpdated = SubstitutionRepository.lastUpdatedText
                                    if (lastUpdated.isNotBlank()) {
                                        val clean = lastUpdated.removePrefix("Letzte Aktualisierung:").trim()
                                        Text(
                                            text = "Letzte Aktualisierung: $clean",
                                            fontSize = 12.sp,
                                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 10.dp, bottom = 12.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    //- Details Infosheet (Bottom Sheet)
    selectedEntryForDetails?.let { detailEntry ->
        // Synchronisiere Zustand falls zwischenzeitlich markiert wurde
        val currentEntry = allEntries.find { it.id == detailEntry.id } ?: detailEntry

        SubstitutionDetailBottomSheet(
            entry = currentEntry,
            onDismissRequest = {
                selectedEntryForDetails = null
            },
            onToggleMark = {
                val previousMarkedState = currentEntry.isMarked
                val newMarked = !previousMarkedState
                SubstitutionStateManager.setMarked(currentEntry.id, newMarked)
                allEntries = allEntries.map {
                    if (it.id == currentEntry.id) it.copy(isMarked = newMarked) else it
                }
                selectedEntryForDetails = currentEntry.copy(isMarked = newMarked)

                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = if (newMarked) "Eintrag markiert" else "Markierung entfernt",
                        actionLabel = "Rückgängig",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        SubstitutionStateManager.setMarked(currentEntry.id, previousMarkedState)
                        allEntries = allEntries.map {
                            if (it.id == currentEntry.id) it.copy(isMarked = previousMarkedState) else it
                        }
                        if (selectedEntryForDetails?.id == currentEntry.id) {
                            selectedEntryForDetails = currentEntry.copy(isMarked = previousMarkedState)
                        }
                    }
                }
            },
            onShare = {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Eintrag geteilt", duration = SnackbarDuration.Short)
                }
            },
            onSaveAsTask = {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Als Aufgabe gespeichert", duration = SnackbarDuration.Short)
                }
            },
            useMaterialYou = useMaterialYou
        )
    }

    if (showReorderTabsSheet) {
        ReorderSubstitutionTabsBottomSheet(
            currentOrder = options,
            onOrderChanged = { newOrder ->
                val currentFilter = options.getOrNull(currentRealPage)
                options = newOrder
                if (currentFilter != null) {
                    val newIndex = newOrder.indexOf(currentFilter)
                    if (newIndex >= 0) {
                        coroutineScope.launch {
                            pagerState.scrollToPage(
                                de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.nearestVirtualTarget(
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
                            de.kjltowinkler.msapp.ui.components.InfinitePagerHelper.nearestVirtualTarget(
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
}

@Preview
@Composable
private fun SubstitutionPlanScreenPreview() {
    AppTheme(darkTheme = true) {
        SubstitutionPlanScreen()
    }
}