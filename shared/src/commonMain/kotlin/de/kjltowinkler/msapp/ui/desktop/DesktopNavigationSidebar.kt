package de.kjltowinkler.msapp.ui.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import de.kjltowinkler.msapp.ui.components.handCursor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.theme.*
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

data class DesktopNavItem(
    val title: String,
    val filledIcon: DrawableResource,
    val outlinedIcon: DrawableResource,
    val badgeCount: Int = 0
)

/**
 * Permanente Navigations-Sidebar für die Desktop-Version der Merianschule App.
 *
 * Beinhaltet:
 * 1. Schullogo & Markenname
 * 2. Navigationspunkte mit Hover-Animationen, Pill-Indikatoren & Badges
 * 3. Benutzer-Chip am unteren Rand mit Profil-Status
 */
@Composable
fun DesktopNavigationSidebar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    accountName: String = "Sebastian Wagner",
    gradeAndSchool: String = "Klasse 9aR • Realschule",
    avatarType: String = "initials",
    avatarColorHex: Long = 0xFF395A3CL,
    avatarUrl: String? = null,
    onProfileClicked: () -> Unit = {},
    onCreateClicked: () -> Unit = {},
    modifier: Modifier = Modifier,
    substitutionBadgeCount: Int = 0,
    tasksBadgeCount: Int = 0,
    examsBadgeCount: Int = 0
) {
    val navItems = listOf(
        DesktopNavItem(
            title = "Startseite",
            filledIcon = Res.drawable.ic_nav_home_filled,
            outlinedIcon = Res.drawable.ic_nav_home_outlined
        ),
        DesktopNavItem(
            title = "Stundenplan",
            filledIcon = Res.drawable.ic_nav_schedule,
            outlinedIcon = Res.drawable.ic_nav_schedule
        ),
        DesktopNavItem(
            title = "Vertretungsplan",
            filledIcon = Res.drawable.ic_nav_event_note,
            outlinedIcon = Res.drawable.ic_nav_event_note,
            badgeCount = substitutionBadgeCount
        ),
        DesktopNavItem(
            title = "Aufgaben",
            filledIcon = Res.drawable.ic_nav_checklist_rtl,
            outlinedIcon = Res.drawable.ic_nav_checklist_rtl,
            badgeCount = tasksBadgeCount
        ),
        DesktopNavItem(
            title = "Klausuren",
            filledIcon = Res.drawable.ic_assignment_filled,
            outlinedIcon = Res.drawable.ic_assignment,
            badgeCount = examsBadgeCount
        )
    )

    Column(
        modifier = modifier
            .width(256.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 16.dp)
    ) {
        // --- 1. SCHUL-BRANDING & LOGO ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .handCursor()
                .clickable { onTabSelected(0) }
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(Res.drawable.app_icon),
                    contentDescription = "Notes+ Logo",
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column {
                Text(
                    text = "Notes+",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = de.kjltowinkler.msapp.theme.getGoogleSansFlexBrandFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                )
                Text(
                    text = "Merianschule",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.2.sp
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // --- GOOGLE WORKSPACE EXTENDED FAB ---
        val fabInteraction = remember { MutableInteractionSource() }
        val isFabHovered by fabInteraction.collectIsHoveredAsState()

        Surface(
            onClick = onCreateClicked,
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shadowElevation = if (isFabHovered) 4.dp else 1.dp,
            interactionSource = fabInteraction,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .height(54.dp)
                .pointerHoverIcon(PointerIcon.Hand)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp, end = 22.dp)
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_add),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = if (selectedTab == 4) "Neue Klausur" else "Erstellen",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // --- 2. NAVIGATIONSEINTRÄGE (GOOGLE PILL STYLE) ---
        navItems.forEachIndexed { index, item ->
            val isSelected = selectedTab == index
            val interactionSource = remember { MutableInteractionSource() }
            val isHovered by interactionSource.collectIsHoveredAsState()

            val targetBgColor = when {
                isSelected -> MaterialTheme.colorScheme.secondaryContainer
                isHovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                else -> Color.Transparent
            }
            val animatedBgColor by animateColorAsState(
                targetValue = targetBgColor,
                animationSpec = tween(durationMillis = 150)
            )

            val contentColor = when {
                isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
                isHovered -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(animatedBgColor)
                    .hoverable(interactionSource)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onTabSelected(index) }
                    )
                    .padding(horizontal = 16.dp)
            ) {
                Icon(
                    painter = painterResource(if (isSelected) item.filledIcon else item.outlinedIcon),
                    contentDescription = item.title,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )

                Spacer(modifier = Modifier.width(14.dp))

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor
                    ),
                    modifier = Modifier.weight(1f)
                )

                // Badge (z. B. Anzahl Vertretungen oder offene Aufgaben)
                if (item.badgeCount > 0) {
                    Text(
                        text = item.badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor
                        ),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // --- 3. PROFIL- & BENUTZER-BEREICH (UNTEN) ---
        val profileInteractionSource = remember { MutableInteractionSource() }
        val isProfileHovered by profileInteractionSource.collectIsHoveredAsState()

        val profileBgColor by animateColorAsState(
            targetValue = if (isProfileHovered) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            animationSpec = tween(durationMillis = 150)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(profileBgColor)
                .hoverable(profileInteractionSource)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(
                    interactionSource = profileInteractionSource,
                    indication = null,
                    onClick = onProfileClicked
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
            ) {
                de.kjltowinkler.msapp.ui.account.AccountAvatar(
                    accountName = accountName,
                    avatarType = avatarType,
                    avatarColorHex = avatarColorHex,
                    avatarUrl = avatarUrl,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = accountName,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = gradeAndSchool,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                painter = painterResource(Res.drawable.ic_info),
                contentDescription = "Konto Details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
