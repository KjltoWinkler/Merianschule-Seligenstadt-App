package de.kjltowinkler.msapp.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.ui.components.textCursor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.getCurrentFormattedDate
import de.kjltowinkler.msapp.theme.*
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Universeller Top-Header für die Desktop-Version der Merianschule App.
 *
 * Beinhaltet:
 * 1. Dynamischer Titel des aktiven Tabs & aktuelles Datum
 * 2. Elegante Desktop-Suchleiste mit Tastaturkürzel-Hinweis (Strg + K)
 * 3. Aktualisieren-Button mit Rotations-Feedback
 * 4. Kontextuelle Schnell-Aktionen (z. B. "+ Neue Aufgabe" im Aufgaben-Tab)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopTopHeader(
    selectedTab: Int,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onRefreshClicked: () -> Unit,
    modifier: Modifier = Modifier,
    searchFocusRequester: FocusRequester = remember { FocusRequester() },
    isRefreshing: Boolean = false,
    onPrimaryActionClicked: () -> Unit = {},
    isDarkTheme: Boolean = false,
    onToggleTheme: (() -> Unit)? = null,
    accountName: String = "Sebastian Wagner",
    avatarType: String = "initials",
    avatarColorHex: Long = 0xFF395A3CL,
    avatarUrl: String? = null,
    onProfileClicked: (() -> Unit)? = null,
    isAdmin: Boolean = false,
    activeAdminSection: AdminSection? = null,
    onAdminMenuClicked: (() -> Unit)? = null
) {
    val tabTitles = listOf("Startseite", "Stundenplan", "Vertretungsplan", "Aufgaben", "Klausuren")
    val currentTitle = activeAdminSection?.let { "Admin • ${it.title}" }
        ?: tabTitles.getOrElse(selectedTab) { "Notes+" }

    val coroutineScope = rememberCoroutineScope()
    val rotationAnim = remember { Animatable(0f) }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            rotationAnim.animateTo(
                targetValue = 360f,
                animationSpec = repeatable(
                    iterations = 3,
                    animation = tween(durationMillis = 800, easing = LinearEasing)
                )
            )
            rotationAnim.snapTo(0f)
        }
    }

    var isSearchFocused by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 24.dp)
    ) {
        // --- 0. ADMIN RAIL MENU BUTTON (OBEN LINKS WENN ADMIN) ---
        if (isAdmin && onAdminMenuClicked != null) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below
                ),
                tooltip = {
                    PlainTooltip {
                        Text("Admin-Menü öffnen")
                    }
                },
                state = rememberTooltipState()
            ) {
                IconButton(
                    onClick = onAdminMenuClicked,
                    modifier = Modifier
                        .size(40.dp)
                        .handCursor()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Menu,
                        contentDescription = "Admin-Menü öffnen",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        // --- 1. TITEL & DATUM ---
        Column(
            modifier = Modifier.widthIn(min = 160.dp)
        ) {
            Text(
                text = currentTitle,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = getCurrentFormattedDate(),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }

        Spacer(modifier = Modifier.width(24.dp))

        // --- 2. GOOGLE-STYLE PILL-SUCHLEISTE (VERKLEINERT FÜR ADMIN) ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = if (isAdmin) 340.dp else 560.dp)
                .height(46.dp)
                .clip(CircleShape)
                .background(
                    if (isSearchFocused || searchQuery.isNotEmpty()) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                )
                .then(
                    if (isSearchFocused) {
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    } else Modifier
                )
                .textCursor()
                .clickable { searchFocusRequester.requestFocus() }
                .padding(horizontal = 16.dp)
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_search),
                contentDescription = "Suchen",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = "Suchen in Plänen & Aufgaben...",
                        style = TextStyle(
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .onFocusChanged { isSearchFocused = it.isFocused }
                )
            }

            if (searchQuery.isNotEmpty()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_close),
                    contentDescription = "Suche löschen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .handCursor()
                        .clickable { onSearchQueryChange("") }
                )
            } else {
                // Shortcut-Pill "Strg K"
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .handCursor()
                        .clickable { searchFocusRequester.requestFocus() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Strg K",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(0.2f))

        // --- 3. LIGHT/DARK THEME TOGGLE ---
        if (onToggleTheme != null) {
            val themeInteraction = remember { MutableInteractionSource() }
            val isThemeHovered by themeInteraction.collectIsHoveredAsState()

            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (isThemeHovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(
                        interactionSource = themeInteraction,
                        indication = null,
                        onClick = onToggleTheme
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isDarkTheme) "Hell" else "Dunkel",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        // --- 4. REFRESH BUTTON MIT HOVER & DREH-EFFEKT ---
        val refreshInteraction = remember { MutableInteractionSource() }
        val isRefreshHovered by refreshInteraction.collectIsHoveredAsState()

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (isRefreshHovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    else Color.Transparent
                )
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(
                    interactionSource = refreshInteraction,
                    indication = null,
                    onClick = {
                        coroutineScope.launch {
                            rotationAnim.snapTo(0f)
                            rotationAnim.animateTo(
                                targetValue = 360f,
                                animationSpec = tween(durationMillis = 500, easing = LinearEasing)
                            )
                        }
                        onRefreshClicked()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_history),
                contentDescription = "Aktualisieren",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(rotationAnim.value)
            )
        }

        // --- 5. KONTEXTUELLE AKTION (Z.B. "+ NEUE AUFGABE" ODER "+ NEUE KLAUSUR") ---
        if (selectedTab == 3 || selectedTab == 4) {
            Spacer(modifier = Modifier.width(12.dp))
            Button(
                onClick = onPrimaryActionClicked,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(40.dp)
                    .pointerHoverIcon(PointerIcon.Hand)
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_add),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (selectedTab == 4) "Neue Klausur" else "Neue Aufgabe",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }

        // --- 6. GOOGLE-STYLE PROFIL-AVATAR OBEN RECHTS ---
        if (onProfileClicked != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onProfileClicked)
            ) {
                de.kjltowinkler.msapp.ui.account.AccountAvatar(
                    accountName = accountName,
                    avatarType = avatarType,
                    avatarColorHex = avatarColorHex,
                    avatarUrl = avatarUrl,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
