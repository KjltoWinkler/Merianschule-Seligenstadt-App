package de.kjltowinkler.msapp.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import de.kjltowinkler.msapp.theme.FigmaBackgroundDark
import de.kjltowinkler.msapp.ui.components.handCursor

/**
 * Dialog zur Auswahl der Erinnerungszeit gemäß `picktime.png`.
 * 
 * Enthält Optionen:
 * - 5 Minuten vorher
 * - 10 Minuten vorher
 * - 15 Minuten vorher
 * - 1 Stunde vorher
 * - 1 Tag vorher
 * - Benutzerdefiniert...
 */
@Composable
fun PickReminderTimeDialog(
    selectedOption: String,
    onOptionSelected: (String) -> Unit,
    onCustomClicked: () -> Unit,
    onDismissRequest: () -> Unit,
    useMaterialYou: Boolean = true
) {
    val options = listOf(
        "5 Minuten vorher",
        "10 Minuten vorher",
        "15 Minuten vorher",
        "1 Stunde vorher",
        "1 Tag vorher",
        "Benutzerdefiniert..."
    )

    ReminderRadioDialog(
        options = options,
        isOptionSelected = { option ->
            if (option == "Benutzerdefiniert...") {
                selectedOption !in options.dropLast(1)
            } else {
                selectedOption == option
            }
        },
        onOptionClicked = { option ->
            if (option == "Benutzerdefiniert...") {
                onCustomClicked()
            } else {
                onOptionSelected(option)
                onDismissRequest()
            }
        },
        onDismissRequest = onDismissRequest,
        useMaterialYou = useMaterialYou
    )
}

/**
 * Dialog zur Auswahl, wie viele Tage vor einer Klausur erinnert werden soll.
 */
@Composable
fun PickExamReminderDaysDialog(
    selectedDays: Int,
    onDaysSelected: (Int) -> Unit,
    onDismissRequest: () -> Unit,
    useMaterialYou: Boolean = true
) {
    val options = listOf(
        1 to "1 Tag vorher",
        2 to "2 Tage vorher",
        3 to "3 Tage vorher",
        5 to "5 Tage vorher",
        7 to "7 Tage vorher (1 Woche)",
        14 to "14 Tage vorher (2 Wochen)"
    )

    ReminderRadioDialog(
        options = options.map { it.second },
        isOptionSelected = { label ->
            options.firstOrNull { it.second == label }?.first == selectedDays
        },
        onOptionClicked = { label ->
            val days = options.firstOrNull { it.second == label }?.first ?: 3
            onDaysSelected(days)
            onDismissRequest()
        },
        onDismissRequest = onDismissRequest,
        useMaterialYou = useMaterialYou
    )
}

@Composable
private fun ReminderRadioDialog(
    options: List<String>,
    isOptionSelected: (String) -> Boolean,
    onOptionClicked: (String) -> Unit,
    onDismissRequest: () -> Unit,
    useMaterialYou: Boolean = true
) {
    val containerColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        Color(0xFF151B15) // Exakter Figma Hex-Wert aus picktime.png
    }

    val textPrimaryColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurface
    } else {
        Color(0xFFDFE9DE)
    }

    val radioSelectedColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(0xFFC7EDC6) // Exakter Figma Hex-Wert für Radio-Grün
    }

    val radioUnselectedColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFFA5ADA2)
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = containerColor,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp, horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOptionClicked(option) }
                            .handCursor()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isOptionSelected(option),
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = radioSelectedColor,
                                unselectedColor = radioUnselectedColor
                            )
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Normal,
                                color = textPrimaryColor
                            )
                        )
                    }
                }
            }
        }
    }
}
