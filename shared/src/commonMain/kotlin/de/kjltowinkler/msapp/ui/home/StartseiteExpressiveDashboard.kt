package de.kjltowinkler.msapp.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.task.TaskItem
import de.kjltowinkler.msapp.data.task.getCurrentTime
import de.kjltowinkler.msapp.data.task.getTodayDate
import de.kjltowinkler.msapp.data.task.parseIsoDate
import de.kjltowinkler.msapp.data.timetable.TimetableDay
import de.kjltowinkler.msapp.data.timetable.TimetableLesson
import de.kjltowinkler.msapp.data.timetable.getInitialTimetableDay
import de.kjltowinkler.msapp.theme.ExpressiveMotion
import de.kjltowinkler.msapp.theme.ExpressiveShapes
import de.kjltowinkler.msapp.theme.expressivePressScale
import de.kjltowinkler.msapp.ui.components.handCursor
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.ic_assignment
import merianschuleseligenstadtapp.shared.generated.resources.ic_chevron_right
import merianschuleseligenstadtapp.shared.generated.resources.ic_nav_checklist_rtl
import merianschuleseligenstadtapp.shared.generated.resources.ic_nav_event_note
import merianschuleseligenstadtapp.shared.generated.resources.ic_nav_schedule
import merianschuleseligenstadtapp.shared.generated.resources.ic_tag_label
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Hero greeting header combining expressive typography, class pill, and a subtly rotating
 * decorative Cookie8 shape badge.
 */
@Composable
fun ExpressiveHeroGreeting(
    accountName: String,
    className: String,
    schoolType: String,
    onBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val firstName = remember(accountName) {
        accountName.trim().substringBefore(" ").ifBlank { "Hallo" }
    }
    val today = remember { getTodayDate() }
    val dayName = remember(today) {
        when (today.dayOfWeek) {
            1 -> "Montag"
            2 -> "Dienstag"
            3 -> "Mittwoch"
            4 -> "Donnerstag"
            5 -> "Freitag"
            6 -> "Samstag"
            0 -> "Sonntag"
            else -> "Heute"
        }
    }
    val monthName = remember(today) {
        when (today.monthNumber) {
            1 -> "Januar"
            2 -> "Februar"
            3 -> "März"
            4 -> "April"
            5 -> "Mai"
            6 -> "Juni"
            7 -> "Juli"
            8 -> "August"
            9 -> "September"
            10 -> "Oktober"
            11 -> "November"
            12 -> "Dezember"
            else -> ""
        }
    }
    val greeting = remember {
        val hour = getCurrentTime().hour
        when {
            hour < 11 -> "Guten Morgen"
            hour < 17 -> "Hallo"
            else -> "Guten Abend"
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "HeroShapeSpin")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 28000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "CookieRotation"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "$dayName, ${today.dayOfMonth}. $monthName",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (className.isNotBlank()) {
                    Surface(
                        shape = ExpressiveShapes.pill,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = if (schoolType.isNotBlank()) "$className · $schoolType" else className,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$greeting, $firstName",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 32.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Box(
            modifier = Modifier
                .size(54.dp)
                .expressivePressScale(0.90f)
                .clickable(onClick = onBadgeClick)
                .handCursor(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .graphicsLayer { rotationZ = rotation }
                    .clip(ExpressiveShapes.Cookie8)
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
            )
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = "Neuigkeiten",
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

private data class QuickActionSpec(
    val label: String,
    val iconRes: DrawableResource,
    val shape: Shape,
    val containerColor: Color,
    val contentColor: Color,
    val badgeCount: Int = 0,
    val badgeColor: Color,
    val onClick: () -> Unit
)

/**
 * Horizontal quick-access strip mixing Expressive shapes (Circle, Squircle, Cookie8, Arch, Clover4)
 * and tonal color roles (primary, secondary, tertiary).
 *
 * Connected motion physics: pressing any button expands it slightly with a spring while gently
 * compressing and nudging neighboring buttons outward, keeping labels fully readable (no truncation).
 */
@Composable
fun ExpressiveQuickActionStrip(
    substitutionCount: Int,
    openTaskCount: Int,
    upcomingExamCount: Int,
    onOpenTimetable: () -> Unit,
    onOpenSubstitutions: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenNews: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actions = listOf(
        QuickActionSpec(
            label = "Stunden",
            iconRes = Res.drawable.ic_nav_schedule,
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            badgeColor = MaterialTheme.colorScheme.primary,
            onClick = onOpenTimetable
        ),
        QuickActionSpec(
            label = "Vertretung",
            iconRes = Res.drawable.ic_nav_event_note,
            shape = ExpressiveShapes.squircle,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            badgeCount = substitutionCount,
            badgeColor = if (substitutionCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            onClick = onOpenSubstitutions
        ),
        QuickActionSpec(
            label = "Aufgaben",
            iconRes = Res.drawable.ic_nav_checklist_rtl,
            shape = ExpressiveShapes.Cookie8,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            badgeCount = openTaskCount,
            badgeColor = MaterialTheme.colorScheme.primary,
            onClick = onOpenTasks
        ),
        QuickActionSpec(
            label = "Klausuren",
            iconRes = Res.drawable.ic_assignment,
            shape = ExpressiveShapes.Arch,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            badgeCount = upcomingExamCount,
            badgeColor = MaterialTheme.colorScheme.primary,
            onClick = onOpenExams
        ),
        QuickActionSpec(
            label = "News",
            iconRes = Res.drawable.ic_tag_label,
            shape = ExpressiveShapes.Clover4,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            badgeColor = MaterialTheme.colorScheme.primary,
            onClick = onOpenNews
        )
    )

    var pressedIndex by remember { mutableStateOf<Int?>(null) }
    var activePulseIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(activePulseIndex) {
        if (activePulseIndex != null) {
            delay(220)
            activePulseIndex = null
        }
    }
    val focusedIndex = pressedIndex ?: activePulseIndex

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        actions.forEachIndexed { index, spec ->
            ExpressiveQuickActionItem(
                index = index,
                focusedIndex = focusedIndex,
                spec = spec,
                onPressChanged = { isPressed ->
                    if (isPressed) {
                        pressedIndex = index
                    } else if (pressedIndex == index) {
                        pressedIndex = null
                    }
                },
                onTriggered = {
                    activePulseIndex = index
                    spec.onClick()
                }
            )
        }
    }
}

@Composable
private fun ExpressiveQuickActionItem(
    index: Int,
    focusedIndex: Int?,
    spec: QuickActionSpec,
    onPressChanged: (Boolean) -> Unit,
    onTriggered: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    LaunchedEffect(isPressed) {
        onPressChanged(isPressed)
    }

    val density = LocalDensity.current
    val distance = focusedIndex?.let { index - it }

    val targetScale = when {
        distance == null -> 1f
        distance == 0 -> 1.10f
        kotlin.math.abs(distance) == 1 -> 0.91f
        else -> 0.95f
    }
    val targetShiftDp = when {
        distance == null || distance == 0 -> 0f
        distance == -1 -> -7f
        distance == 1 -> 7f
        distance < -1 -> -3f
        else -> 3f
    }
    val targetLiftDp = if (distance == 0) -3f else 0f
    val targetShapeWidth = if (distance == 0) 68.dp else 56.dp

    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "QuickActionScale"
    )
    val animatedShiftX by animateFloatAsState(
        targetValue = targetShiftDp,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "QuickActionShiftX"
    )
    val animatedLiftY by animateFloatAsState(
        targetValue = targetLiftDp,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "QuickActionLiftY"
    )
    val animatedShapeWidth by animateDpAsState(
        targetValue = targetShapeWidth,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "QuickActionWidth"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(min = 74.dp)
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                translationX = with(density) { animatedShiftX.dp.toPx() }
                translationY = with(density) { animatedLiftY.dp.toPx() }
            }
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onTriggered
            )
            .handCursor()
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(animatedShapeWidth)
                    .height(56.dp)
                    .clip(spec.shape)
                    .background(spec.containerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(spec.iconRes),
                    contentDescription = spec.label,
                    tint = spec.contentColor,
                    modifier = Modifier.size(24.dp)
                )
            }

            if (spec.badgeCount > 0) {
                Surface(
                    shape = ExpressiveShapes.pill,
                    color = spec.badgeColor,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-2).dp)
                ) {
                    Text(
                        text = if (spec.badgeCount > 99) "99+" else spec.badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (spec.badgeColor == MaterialTheme.colorScheme.error) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        },
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (distance == 0) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (distance == 0) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible
        )
    }
}

/**
 * Asymmetric Bento Hero Row highlighting the next lesson and current substitution count
 * using contrasting corner radii and tonal color mapping.
 */
@Composable
fun ExpressiveHeroBentoRow(
    lessonsToday: List<TimetableLesson>,
    targetDay: TimetableDay,
    substitutionsCount: Int,
    cancellationCount: Int,
    onOpenTimetable: () -> Unit,
    onOpenSubstitutions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val now = remember { getCurrentTime() }
    val today = remember { getTodayDate() }
    val isToday = remember(targetDay, today) {
        when (today.dayOfWeek) {
            1 -> targetDay == TimetableDay.MONTAG
            2 -> targetDay == TimetableDay.DIENSTAG
            3 -> targetDay == TimetableDay.MITTWOCH
            4 -> targetDay == TimetableDay.DONNERSTAG
            5 -> targetDay == TimetableDay.FREITAG
            else -> false
        }
    }

    val nextLesson = remember(lessonsToday, now, isToday) {
        if (!isToday) {
            lessonsToday.firstOrNull()
        } else {
            val currentMin = now.hour * 60 + now.minute
            lessonsToday.firstOrNull { lesson ->
                val endPart = lesson.timeRange.split("-").lastOrNull()?.trim()
                val segs = endPart?.split(":")
                val endMin = if (segs != null && segs.size >= 2) {
                    (segs[0].toIntOrNull() ?: 23) * 60 + (segs[1].take(2).toIntOrNull() ?: 59)
                } else {
                    23 * 60
                }
                endMin > currentMin
            } ?: lessonsToday.firstOrNull()
        }
    }

    val cardColorLeft = MaterialTheme.colorScheme.primaryContainer
    val onCardLeft = MaterialTheme.colorScheme.onPrimaryContainer

    val hasCancellations = cancellationCount > 0
    val cardColorRight = when {
        hasCancellations -> MaterialTheme.colorScheme.errorContainer
        substitutionsCount > 0 -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val onCardRight = when {
        hasCancellations -> MaterialTheme.colorScheme.onErrorContainer
        substitutionsCount > 0 -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary Hero Card: Next Lesson
        Surface(
            modifier = Modifier
                .weight(1.48f)
                .height(148.dp)
                .expressivePressScale(0.96f)
                .clip(ExpressiveShapes.hero)
                .clickable(onClick = onOpenTimetable)
                .handCursor(),
            shape = ExpressiveShapes.hero,
            color = cardColorLeft
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Subtle decorative circle accent
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .align(Alignment.TopEnd)
                        .offset(x = 22.dp, y = (-22).dp)
                        .clip(ExpressiveShapes.Sunny)
                        .background(onCardLeft.copy(alpha = 0.08f))
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = onCardLeft.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isToday) "Nächste Stunde" else targetDay.displayName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = onCardLeft.copy(alpha = 0.85f)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (nextLesson != null) {
                        Text(
                            text = nextLesson.subject,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                lineHeight = 26.sp
                            ),
                            color = onCardLeft,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = ExpressiveShapes.pill,
                                color = onCardLeft.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "${nextLesson.periodNumber}. Std · ${nextLesson.timeRange.substringBefore("-").trim()}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = onCardLeft,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1
                                )
                            }
                            if (nextLesson.room.isNotBlank()) {
                                Surface(
                                    shape = ExpressiveShapes.pill,
                                    color = onCardLeft.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = nextLesson.room,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = onCardLeft,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Freier Tag",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = onCardLeft
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Kein Unterricht eingetragen",
                            style = MaterialTheme.typography.bodySmall,
                            color = onCardLeft.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }

        // Secondary Contrast Card: Substitutions
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(148.dp)
                .expressivePressScale(0.96f)
                .clip(ExpressiveShapes.squircle)
                .clickable(onClick = onOpenSubstitutions)
                .handCursor(),
            shape = ExpressiveShapes.squircle,
            color = cardColorRight
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .align(Alignment.BottomEnd)
                        .offset(x = 20.dp, y = 20.dp)
                        .clip(ExpressiveShapes.SoftBurst)
                        .background(onCardRight.copy(alpha = 0.10f))
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = onCardRight,
                        modifier = Modifier.size(20.dp)
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    Text(
                        text = substitutionsCount.toString(),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 42.sp,
                            lineHeight = 44.sp
                        ),
                        color = onCardRight
                    )
                    Text(
                        text = when {
                            substitutionsCount == 0 -> "Alles regulär"
                            hasCancellations -> "$cancellationCount Entfall"
                            substitutionsCount == 1 -> "Vertretung"
                            else -> "Vertretungen"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = onCardRight.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Grouped Expressive section container ("Contain content for emphasis").
 */
@Composable
fun ExpressiveGroupedSection(
    title: String,
    badgeText: String? = null,
    actionLabel: String = "Alle",
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val outerContainerColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = ExpressiveShapes.sectionContainer,
        color = outerContainerColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            shape = ExpressiveShapes.pill,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onActionClick,
                    shape = ExpressiveShapes.pill,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .handCursor(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(Res.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            content()
        }
    }
}

/**
 * Grouped substitution rows inside an ExpressiveGroupedSection.
 */
@Composable
fun ExpressiveSubstitutionPreviewSection(
    entries: List<SubstitutionEntry>,
    onEntryClick: (SubstitutionEntry) -> Unit,
    onSeeAllClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (entries.isEmpty()) return

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val innerCardColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val previewItems = entries.take(3)
    ExpressiveGroupedSection(
        title = "Vertretungsplan",
        badgeText = entries.size.toString(),
        actionLabel = "Alle",
        onActionClick = onSeeAllClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            previewItems.forEachIndexed { index, entry ->
                val isCancellation = entry.type.contains("Entfall", ignoreCase = true)
                val pillBg = if (isCancellation) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                }
                val pillFg = if (isCancellation) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .expressivePressScale(0.98f)
                        .clip(ExpressiveShapes.groupedItem(index, previewItems.size))
                        .clickable { onEntryClick(entry) }
                        .handCursor(),
                    shape = ExpressiveShapes.groupedItem(index, previewItems.size),
                    color = innerCardColor
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(if (isCancellation) ExpressiveShapes.Cookie8 else ExpressiveShapes.squircle)
                                .background(pillBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = entry.period.filter { it.isDigit() }.ifBlank { "!" },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = pillFg
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.subject.ifBlank { entry.type },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = entry.details.ifBlank { entry.roomInfo }.ifBlank { entry.dayLabel },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = ExpressiveShapes.pill,
                            color = pillBg
                        ) {
                            Text(
                                text = entry.type,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = pillFg,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Grouped upcoming tasks & next exam preview section.
 */
@Composable
fun ExpressiveTasksAndExamsSection(
    openTasks: List<TaskItem>,
    upcomingExam: ExamItem?,
    onTaskClick: (TaskItem) -> Unit,
    onExamClick: (ExamItem) -> Unit,
    onSeeAllTasksClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (openTasks.isEmpty() && upcomingExam == null) return

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val innerCardColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val displayedTasks = openTasks.take(3)
    val totalCount = displayedTasks.size + (if (upcomingExam != null) 1 else 0)
    var currentIndex = 0

    ExpressiveGroupedSection(
        title = "Anstehend",
        badgeText = (openTasks.size + if (upcomingExam != null) 1 else 0).toString(),
        actionLabel = "Aufgaben",
        onActionClick = onSeeAllTasksClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (upcomingExam != null) {
                val itemShape = ExpressiveShapes.groupedItem(currentIndex, totalCount)
                currentIndex++
                val daysLeftLabel = remember(upcomingExam.date) {
                    val today = getTodayDate()
                    val examDate = parseIsoDate(upcomingExam.date)
                    if (examDate == null) {
                        upcomingExam.date
                    } else {
                        val diff = daysBetweenDates(today, examDate)
                        when {
                            diff == 0 -> "Heute"
                            diff == 1 -> "Morgen"
                            diff > 1 -> "in $diff T."
                            else -> upcomingExam.date
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .expressivePressScale(0.98f)
                        .clip(itemShape)
                        .clickable { onExamClick(upcomingExam) }
                        .handCursor(),
                    shape = itemShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(ExpressiveShapes.Arch)
                                .background(MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = upcomingExam.subject.ifBlank { upcomingExam.title },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = upcomingExam.title.ifBlank { "Klausur / Klassenarbeit" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = ExpressiveShapes.pill,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = daysLeftLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            displayedTasks.forEach { task ->
                val itemShape = ExpressiveShapes.groupedItem(currentIndex, totalCount)
                currentIndex++

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .expressivePressScale(0.98f)
                        .clip(itemShape)
                        .clickable { onTaskClick(task) }
                        .handCursor(),
                    shape = itemShape,
                    color = innerCardColor
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (task.isStarred) Icons.Rounded.Star else Icons.Rounded.CheckCircleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = listOfNotNull(
                                task.subject.takeIf { it.isNotBlank() },
                                task.dueDate.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun daysBetweenDates(
    from: de.kjltowinkler.msapp.data.task.SimpleDate,
    to: de.kjltowinkler.msapp.data.task.SimpleDate
): Int {
    fun toEpochDay(d: de.kjltowinkler.msapp.data.task.SimpleDate): Int {
        var y = d.year
        var m = d.monthNumber
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val era = y / 400
        val yoe = y - era * 400
        val doy = (153 * (m - 3) + 2) / 5 + d.dayOfMonth - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe
    }
    return toEpochDay(to) - toEpochDay(from)
}
