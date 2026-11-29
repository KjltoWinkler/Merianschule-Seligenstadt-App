package de.kjltowinkler.msapp.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.schoolway.SchoolWayPlanner
import de.kjltowinkler.msapp.data.schoolway.SchoolWayRepository
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import kotlinx.coroutines.launch

/**
 * Kompakte Live-Übersichtskarte für "Mein Schulweg":
 * Zeigt Aufstehzeit, Losgehzeit, nächsten RMV-Bus und Verspätungsstatus.
 */
@Composable
fun SchoolWayLiveCard(
    modifier: Modifier = Modifier,
    useMaterialYou: Boolean = true,
    onOpenSettings: (() -> Unit)? = null
) {
    val config = SchoolWayRepository.currentConfig
    val departures = SchoolWayRepository.liveDepartures
    val isLoading = SchoolWayRepository.isLoadingDepartures
    val source = SchoolWayRepository.liveSource
    val statusMessage = SchoolWayRepository.liveStatusMessage
    val scope = rememberCoroutineScope()

    LaunchedEffect(
        config.morningStartStop,
        config.morningStartStopId,
        config.busLine
    ) {
        SchoolWayRepository.refreshDepartures(isMorningDirection = true)
        SchoolWayPlanner.checkAndNotifyDelays()
    }

    val plan = remember(config, departures) {
        SchoolWayPlanner.calculateMorningPlan(config = config, departures = departures)
    }

    val cardBackground = if (useMaterialYou) MaterialTheme.colorScheme.surfaceContainer else Color(0xFF151B15)
    val tileBackground = if (useMaterialYou) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFF1F271F)
    val textPrimary = if (useMaterialYou) MaterialTheme.colorScheme.onSurface else Color(0xFFDFE9DE)
    val textSecondary = if (useMaterialYou) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFA5ADA2)
    val accentColor = if (useMaterialYou) MaterialTheme.colorScheme.primary else Color(0xFFABD0AA)
    val warningColor = Color(0xFFFFB74D)
    val errorColor = Color(0xFFFF6B6B)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBackground,
        modifier = modifier
            .fillMaxWidth()
            .then(if (onOpenSettings != null) Modifier.clickable(onClick = onOpenSettings) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Mein Schulweg",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = getQuicksandFontFamily(),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = textPrimary
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val badgeColor = if (source == "rmv_live") accentColor else textSecondary
                        Surface(
                            shape = CircleShape,
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (source == "rmv_live") "RMV Live" else "Fahrplan",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = badgeColor,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val lessonNote = if (plan.isFirstPeriodCancelled) {
                        "${plan.targetDayLabel}: 1. Std. entfällt • Start ${plan.firstLessonStartTime} (${plan.firstLessonSubject})"
                    } else {
                        "${plan.targetDayLabel}: Start ${plan.firstLessonStartTime} Uhr (${plan.firstLessonSubject})"
                    }
                    Text(
                        text = lessonNote,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = textSecondary,
                            fontSize = 12.5.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        scope.launch {
                            SchoolWayRepository.refreshDepartures(isMorningDirection = true)
                            SchoolWayPlanner.checkAndNotifyDelays()
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier.size(36.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "RMV-Daten aktualisieren",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3 Kacheln: Aufstehen | Losgehen | Nächster Bus
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    icon = Icons.Rounded.Alarm,
                    label = "Aufstehen",
                    value = plan.wakeUpTime ?: "--:--",
                    subtext = "${config.morningRoutineMinutes} Min. Routine",
                    tileBackground = tileBackground,
                    accentColor = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    icon = Icons.Rounded.DirectionsWalk,
                    label = "Losgehen",
                    value = plan.leaveHomeTime ?: "--:--",
                    subtext = plan.minutesUntilLeave?.let { "in $it min" } ?: "${config.walkingMinutes} Min. Weg",
                    tileBackground = tileBackground,
                    accentColor = accentColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    modifier = Modifier.weight(1f)
                )
                val busValue = plan.recommendedBus?.effectiveTime ?: "--:--"
                val busAccent = when {
                    plan.isCancelled -> errorColor
                    plan.delayMinutes > 0 -> warningColor
                    else -> accentColor
                }
                val busSub = when {
                    plan.isCancelled -> "Fällt aus!"
                    plan.delayMinutes > 0 -> "+${plan.delayMinutes} Min."
                    plan.minutesUntilBus != null -> "in ${plan.minutesUntilBus} min"
                    else -> plan.recommendedBus?.line ?: config.busLine.ifBlank { "Bus" }
                }
                MetricTile(
                    icon = Icons.Rounded.DirectionsBus,
                    label = plan.recommendedBus?.line ?: "Bus",
                    value = busValue,
                    subtext = busSub,
                    tileBackground = tileBackground,
                    accentColor = busAccent,
                    textPrimary = textPrimary,
                    textSecondary = if (plan.hasDelay) busAccent else textSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            if (departures.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                departures.take(3).forEach { dep ->
                    val delayTag = when {
                        dep.cancelled -> " • Ausfall"
                        dep.delayMinutes > 0 -> " • +${dep.delayMinutes}'"
                        else -> ""
                    }
                    val rowColor = when {
                        dep.cancelled -> errorColor
                        dep.delayMinutes > 0 -> warningColor
                        else -> textSecondary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${dep.line} → ${dep.direction}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = textSecondary,
                                fontSize = 12.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${dep.effectiveTime}$delayTag",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = rowColor,
                                fontWeight = if (dep.delayMinutes > 0 || dep.cancelled) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        )
                    }
                }
            }

            if (!statusMessage.isNullOrBlank() && source != "rmv_live") {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = textSecondary.copy(alpha = 0.8f),
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    subtext: String,
    tileBackground: Color,
    accentColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tileBackground)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = textSecondary,
                    fontSize = 11.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = getQuicksandFontFamily(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = textPrimary
            )
        )
        Text(
            text = subtext,
            style = MaterialTheme.typography.labelSmall.copy(
                color = textSecondary,
                fontSize = 11.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
