package de.kjltowinkler.msapp.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.backend.SchoolInfoDto
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.ic_arrow_drop_down
import merianschuleseligenstadtapp.shared.generated.resources.ic_school
import org.jetbrains.compose.resources.painterResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolSelectorField(
    modifier: Modifier = Modifier,
    useDesktopColors: Boolean = false,
    onSchoolSelected: (SchoolInfoDto) -> Unit = {}
) {
    var schools by remember {
        mutableStateOf(
            listOf(
                SchoolInfoDto(
                    id = BackendApiClient.DEFAULT_SCHOOL_ID,
                    name = "Merianschule Seligenstadt",
                    shortName = "Merianschule",
                    city = "Seligenstadt",
                    isDefault = true
                )
            )
        )
    }
    var selectedSchoolId by remember { mutableStateOf(BackendApiClient.selectedSchoolId) }
    var expanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        BackendApiClient.fetchSchools().onSuccess { fetched ->
            if (fetched.isNotEmpty()) {
                schools = fetched
                if (fetched.none { it.id == selectedSchoolId }) {
                    val def = fetched.firstOrNull { it.isDefault } ?: fetched.first()
                    selectedSchoolId = def.id
                    BackendApiClient.selectSchool(def.id)
                }
            }
        }
    }

    val activeSchool = schools.firstOrNull { it.id == selectedSchoolId } ?: schools.first()

    val containerColor = if (useDesktopColors) Color(0xFF0B0B0D) else MaterialTheme.colorScheme.surface
    val borderColor = if (useDesktopColors) Color(0xFF79747E) else MaterialTheme.colorScheme.outline
    val focusedColor = if (useDesktopColors) Color(0xFFA9CAE8) else MaterialTheme.colorScheme.primary
    val textColor = if (useDesktopColors) Color(0xFFE6E1E5) else MaterialTheme.colorScheme.onSurface
    val labelColor = if (useDesktopColors) Color(0xFFA7A8A4) else MaterialTheme.colorScheme.onSurfaceVariant

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = activeSchool.name,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Schule") },
            leadingIcon = {
                Icon(
                    painter = painterResource(Res.drawable.ic_school),
                    contentDescription = null,
                    tint = focusedColor,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_drop_down),
                    contentDescription = "Schule auswählen",
                    tint = labelColor,
                    modifier = Modifier.size(22.dp)
                )
            },
            shape = RoundedCornerShape(4.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = focusedColor,
                unfocusedBorderColor = borderColor,
                focusedLabelColor = focusedColor,
                unfocusedLabelColor = labelColor,
                focusedTextColor = textColor,
                unfocusedTextColor = textColor,
                focusedContainerColor = containerColor,
                unfocusedContainerColor = containerColor
            ),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(
                if (useDesktopColors) Color(0xFF1A1B20) else MaterialTheme.colorScheme.surfaceContainerHigh
            )
        ) {
            schools.forEach { school ->
                val isSelected = school.id == selectedSchoolId
                DropdownMenuItem(
                    text = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = school.name,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isSelected) focusedColor else textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (school.city.isNotBlank()) {
                                Text(
                                    text = school.city,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = labelColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    onClick = {
                        selectedSchoolId = school.id
                        BackendApiClient.selectSchool(school.id)
                        expanded = false
                        onSchoolSelected(school)
                    }
                )
            }
        }
    }
}
