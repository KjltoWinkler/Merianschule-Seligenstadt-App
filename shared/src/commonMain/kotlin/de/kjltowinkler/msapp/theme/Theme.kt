package de.kjltowinkler.msapp.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

val AppExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
expect fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
)

/**
 * Container-Farbe speziell für Content-Cards innerhalb von Screens
 * (z. B. Aufgaben-Liste, Vertretungsplan-Einträge, Stundenplan-Karten).
 *
 * Im Dark Mode wird eine nuancierte Zwischenstufe (ca. Tone 6.5–7) zwischen
 * surfaceContainerLowest (Tone 4) und surfaceContainerLow (Tone 10) gewählt:
 * spürbar dunkler als normale Container, aber mit echter dynamischer Tönung und nicht pechschwarz.
 * Navbar, Tabs, BottomSheets und Dialoge behalten ihre Standard-Container-Farben.
 * Im Light Mode wird die reguläre surfaceContainer-Farbe verwendet.
 */
@Composable
fun screenCardContainerColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) {
        lerp(
            MaterialTheme.colorScheme.surfaceContainerLowest,
            MaterialTheme.colorScheme.surfaceContainerLow,
            0.7f
        )
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
}

/**
 * Spezielles Theme für die Desktop- und Webversion im modernen Google-Workspace-Stil:
 * Unterstützt Light & Dark Mode mit Material-3-Tonal-Surfaces.
 */
@Composable
fun DesktopTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val typography = getAppTypography()
    MaterialTheme(
        colorScheme = if (darkTheme) GoogleWorkspaceDarkColorScheme else GoogleWorkspaceLightColorScheme,
        typography = typography,
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalTextStyle provides typography.bodyMedium,
                content = content
            )
        }
    )
}

