package de.kjltowinkler.msapp.ui.substitution

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.substitution.SubstitutionEntry
import de.kjltowinkler.msapp.data.timetable.TimetableRepository
import de.kjltowinkler.msapp.theme.ExpressiveMotion
import de.kjltowinkler.msapp.theme.ExpressiveShapes
import de.kjltowinkler.msapp.theme.expressivePressScale
import de.kjltowinkler.msapp.ui.components.handCursor
import kotlinx.coroutines.delay
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.ic_nav_event_note
import merianschuleseligenstadtapp.shared.generated.resources.ic_star_filled
import merianschuleseligenstadtapp.shared.generated.resources.ic_star_outline
import org.jetbrains.compose.resources.painterResource

@Composable
fun SubstitutionItemCard(
    entry: SubstitutionEntry,
    onToggleMark: (SubstitutionEntry) -> Unit,
    onClick: () -> Unit = {},
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(28.dp),
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    showBottomDivider: Boolean = false
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    LaunchedEffect(isHighlighted) {
        if (isHighlighted) {
            delay(150)
            try {
                bringIntoViewRequester.bringIntoView()
            } catch (_: Throwable) {}
        }
    }

    val defaultContainerColor = de.kjltowinkler.msapp.theme.screenCardContainerColor()
    val highlightTargetColor = lerp(
        defaultContainerColor,
        MaterialTheme.colorScheme.primary,
        0.12f
    )

    val cardBg by animateColorAsState(
        targetValue = if (isHighlighted) highlightTargetColor else defaultContainerColor,
        animationSpec = ExpressiveMotion.effectsDefault(),
        label = "SubstitutionCardBg"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .expressivePressScale(0.98f)
            .bringIntoViewRequester(bringIntoViewRequester)
            .handCursor()
            .clickable { onClick() },
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = cardBg
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SubstitutionEntryBlock(
                entry = entry,
                onToggleMark = onToggleMark
            )
            if (showBottomDivider) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    thickness = 1.dp
                )
            }
        }
    }
}

@Composable
private fun SubstitutionEntryBlock(
    entry: SubstitutionEntry,
    onToggleMark: (SubstitutionEntry) -> Unit
) {
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = MaterialTheme.colorScheme.primary

    val isCancellation = entry.type.equals("Entfall", ignoreCase = true)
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
    val starScale by animateFloatAsState(
        targetValue = if (entry.isMarked) 1.18f else 1f,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "SubstitutionStarScale"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        // Zeile 1: Expressive Period-Badge + Kopfzeile (Fach · Klasse) & Status-Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(if (isCancellation) ExpressiveShapes.Cookie8 else ExpressiveShapes.squircle)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = entry.period.filter { it.isDigit() }.ifBlank { "!" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = badgeTint
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = entry.subject.ifBlank { entry.period },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = primaryTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaText = listOfNotNull(
                        entry.period.takeIf { it.isNotBlank() && entry.subject.isNotBlank() },
                        entry.className.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    if (metaText.isNotBlank()) {
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelMedium,
                            color = secondaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Status-Pill (Typ des Eintrags) & Neu-Indikator
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val badgeLabel = entry.type.ifBlank { entry.time }
                if (badgeLabel.isNotBlank()) {
                    Surface(
                        shape = ExpressiveShapes.pill,
                        color = badgeBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_nav_event_note),
                                contentDescription = badgeLabel,
                                tint = badgeTint,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeTint,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (entry.isNew) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Zeile 2: Details (z.B. "Hr. Müller statt Fr. Schmidt")
        val formattedDetails = TimetableRepository.formatDetailsWithTeacherNames(entry.details)
        Text(
            text = formattedDetails,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            ),
            color = primaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Zeile 3: Raum / Info links & Stern-Button rechts
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = entry.roomInfo,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                color = secondaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(12.dp))

            // Stern Markierungs-Button mit Spring-Skalierung
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        scaleX = starScale
                        scaleY = starScale
                    }
                    .clip(CircleShape)
                    .handCursor()
                    .clickable { onToggleMark(entry) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        if (entry.isMarked) Res.drawable.ic_star_filled else Res.drawable.ic_star_outline
                    ),
                    contentDescription = if (entry.isMarked) "Eintrag entmarkieren" else "Eintrag markieren",
                    tint = if (entry.isMarked) accentColor else secondaryTextColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
