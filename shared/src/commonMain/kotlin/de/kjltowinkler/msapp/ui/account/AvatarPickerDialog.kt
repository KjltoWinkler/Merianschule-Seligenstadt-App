package de.kjltowinkler.msapp.ui.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import de.kjltowinkler.msapp.data.auth.UpdateProfileRequest
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.ui.components.handCursor
import de.kjltowinkler.msapp.util.rememberPlatformImagePicker
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource

/**
 * Dialog zur Auswahl und Anpassung des Profilbilds.
 * Unterstützt ein eigenes sicheres Profilbild (mit Google Fotos Zuschneide-Screen),
 * Vorlagen (Maskottchen, Schullogo) oder Initialen mit Farbwahl.
 */
@Composable
fun AvatarPickerDialog(
    accountName: String,
    currentAvatarType: String,
    currentAvatarColorHex: Long,
    currentAvatarUrl: String? = null,
    onDismissRequest: () -> Unit,
    onAvatarSelected: (avatarType: String, avatarColorHex: Long, avatarUrl: String?) -> Unit,
    useMaterialYou: Boolean = true
) {
    val coroutineScope = rememberCoroutineScope()

    var selectedType by remember { mutableStateOf(currentAvatarType) }
    var selectedColorHex by remember { mutableStateOf(currentAvatarColorHex) }
    var selectedAvatarUrl by remember { mutableStateOf(currentAvatarUrl) }

    var selectedLocalBytes by remember { mutableStateOf<ByteArray?>(null) }
    var selectedLocalBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var selectedMimeType by remember { mutableStateOf("image/jpeg") }

    var showCropScreen by remember { mutableStateOf(false) }
    var pendingCropBytes by remember { mutableStateOf<ByteArray?>(null) }

    var isUploading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val pickImage = rememberPlatformImagePicker { bytes, mimeType ->
        try {
            pendingCropBytes = bytes
            selectedMimeType = mimeType
            showCropScreen = true
            errorMessage = null
        } catch (t: Throwable) {
            errorMessage = "Bild konnte nicht geöffnet werden: ${t.message}"
        }
    }

    val dialogBg = if (useMaterialYou) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFF202820)
    }

    val cardSurface = if (useMaterialYou) {
        MaterialTheme.colorScheme.surface
    } else {
        Color(0xFF151B15)
    }

    val primaryColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(0xFF8CD88C)
    }

    val onSurfaceColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurface
    } else {
        Color(0xFFDFE9DE)
    }

    val onSurfaceVariantColor = if (useMaterialYou) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFFA5ADA2)
    }

    val avatarColorPalette = listOf(
        0xFF1A73E8L, // Google Blue
        0xFF395A3CL, // Merianschule Green
        0xFF00796BL, // Teal
        0xFF6B4FA2L, // Purple
        0xFFC5221FL, // Google Red
        0xFFE37400L  // Amber
    )

    // --- GOOGLE FOTOS STYLE CROP SCREEN ---
    if (showCropScreen && pendingCropBytes != null) {
        AvatarCropScreen(
            imageBytes = pendingCropBytes!!,
            onDismissRequest = {
                showCropScreen = false
                pendingCropBytes = null
            },
            onCropConfirmed = { croppedBytes ->
                try {
                    val bmp = croppedBytes.decodeToImageBitmap()
                    selectedLocalBytes = croppedBytes
                    selectedLocalBitmap = bmp
                    selectedMimeType = "image/jpeg"
                    selectedType = "custom"
                    showCropScreen = false
                    pendingCropBytes = null
                    errorMessage = null
                } catch (t: Throwable) {
                    errorMessage = "Fehler beim Vorbereiten des Bildes: ${t.message}"
                    showCropScreen = false
                }
            },
            useMaterialYou = useMaterialYou
        )
    }

    Dialog(onDismissRequest = {
        if (!isUploading && !showCropScreen) onDismissRequest()
    }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dialogBg,
            shadowElevation = 16.dp,
            modifier = Modifier
                .widthIn(min = 340.dp, max = 440.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header mit Titel & Schließen-Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Profilbild ändern",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { if (!isUploading) onDismissRequest() },
                        enabled = !isUploading,
                        modifier = Modifier
                            .size(36.dp)
                            .handCursor()
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = "Schließen",
                            tint = onSurfaceVariantColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Google-Style Vorschau-Card
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cardSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 22.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .border(2.dp, primaryColor, CircleShape)
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedType == "custom" && selectedLocalBitmap != null) {
                                Image(
                                    bitmap = selectedLocalBitmap!!,
                                    contentDescription = "Profilbild Vorschau",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            } else {
                                AccountAvatar(
                                    accountName = accountName,
                                    avatarType = selectedType,
                                    avatarColorHex = selectedColorHex,
                                    avatarUrl = if (selectedType == "custom") selectedAvatarUrl else null,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = if (selectedType == "custom" && (selectedLocalBitmap != null || !selectedAvatarUrl.isNullOrBlank())) {
                                "Eigenes Foto"
                            } else {
                                "Initialen-Avatar"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                color = onSurfaceVariantColor
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Foto-Aktionen (Pill Buttons)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = { pickImage() },
                                enabled = !isUploading,
                                modifier = Modifier
                                    .height(40.dp)
                                    .handCursor(),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                shape = CircleShape
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_edit),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (selectedType == "custom" && (selectedLocalBitmap != null || selectedAvatarUrl != null)) {
                                        "Anderes Foto"
                                    } else {
                                        "Foto wählen"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            if (selectedType == "custom" && selectedLocalBytes != null) {
                                FilledTonalIconButton(
                                    onClick = {
                                        pendingCropBytes = selectedLocalBytes
                                        showCropScreen = true
                                    },
                                    enabled = !isUploading,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .handCursor()
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_crop),
                                        contentDescription = "Zuschneiden",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (selectedType == "custom" || !selectedAvatarUrl.isNullOrBlank() || selectedLocalBitmap != null) {
                                OutlinedIconButton(
                                    onClick = {
                                        selectedType = "initials"
                                        selectedLocalBytes = null
                                        selectedLocalBitmap = null
                                        selectedAvatarUrl = null
                                    },
                                    enabled = !isUploading,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .handCursor(),
                                    colors = IconButtonDefaults.outlinedIconButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_delete),
                                        contentDescription = "Foto entfernen",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // --- Initialen-Farbe wählen ---
                Text(
                    text = "Hintergrundfarbe (Initialen)",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        color = onSurfaceVariantColor
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    avatarColorPalette.forEach { colorHex ->
                        val isColorSelected = selectedType != "custom" && selectedColorHex == colorHex
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(colorHex))
                                .then(
                                    if (isColorSelected) {
                                        Modifier.border(2.5.dp, onSurfaceColor, CircleShape)
                                    } else Modifier
                                )
                                .handCursor()
                                .clickable(enabled = !isUploading) {
                                    selectedType = "initials"
                                    selectedColorHex = colorHex
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isColorSelected) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_check),
                                    contentDescription = "Ausgewählt",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Footer Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismissRequest,
                        enabled = !isUploading,
                        modifier = Modifier.handCursor()
                    ) {
                        Text(
                            text = "Abbrechen",
                            color = primaryColor,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (isUploading) return@Button

                            if (selectedType == "custom" && selectedLocalBytes != null) {
                                if (BackendApiClient.isLoggedIn) {
                                    isUploading = true
                                    errorMessage = null
                                    coroutineScope.launch {
                                        val result = BackendApiClient.uploadAvatar(
                                            bytes = selectedLocalBytes!!,
                                            mimeType = selectedMimeType
                                        )
                                        isUploading = false
                                        result.onSuccess { updatedUser ->
                                            selectedLocalBitmap?.let { bmp ->
                                                updatedUser.avatarUrl?.let { url ->
                                                    AvatarImageLoader.setCache(url, bmp)
                                                }
                                            }
                                            onAvatarSelected("custom", selectedColorHex, updatedUser.avatarUrl)
                                            onDismissRequest()
                                        }.onFailure { err ->
                                            errorMessage = err.message ?: "Upload fehlgeschlagen"
                                        }
                                    }
                                } else {
                                    selectedLocalBitmap?.let { bmp ->
                                        val mockUrl = "mock://avatar/local"
                                        AvatarImageLoader.setCache(mockUrl, bmp)
                                        onAvatarSelected("custom", selectedColorHex, mockUrl)
                                    } ?: run {
                                        onAvatarSelected("custom", selectedColorHex, null)
                                    }
                                    onDismissRequest()
                                }
                            } else if (currentAvatarType == "custom" && selectedType != "custom") {
                                if (BackendApiClient.isLoggedIn) {
                                    isUploading = true
                                    errorMessage = null
                                    coroutineScope.launch {
                                        BackendApiClient.deleteAvatar()
                                        BackendApiClient.updateProfile(
                                            UpdateProfileRequest(
                                                avatarType = selectedType,
                                                avatarColorHex = selectedColorHex,
                                                avatarUrl = null
                                            )
                                        )
                                        isUploading = false
                                        onAvatarSelected(selectedType, selectedColorHex, null)
                                        onDismissRequest()
                                    }
                                } else {
                                    onAvatarSelected(selectedType, selectedColorHex, null)
                                    onDismissRequest()
                                }
                            } else {
                                onAvatarSelected(selectedType, selectedColorHex, selectedAvatarUrl)
                                onDismissRequest()
                            }
                        },
                        enabled = !isUploading,
                        modifier = Modifier.handCursor(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryColor
                        ),
                        shape = CircleShape
                    ) {
                        if (isUploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = if (useMaterialYou) MaterialTheme.colorScheme.onPrimary else Color(0xFF00390E),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Wird gespeichert...",
                                fontWeight = FontWeight.Bold,
                                color = if (useMaterialYou) MaterialTheme.colorScheme.onPrimary else Color(0xFF00390E)
                            )
                        } else {
                            Text(
                                text = "Speichern",
                                fontWeight = FontWeight.Bold,
                                color = if (useMaterialYou) MaterialTheme.colorScheme.onPrimary else Color(0xFF00390E)
                            )
                        }
                    }
                }
            }
        }
    }
}
