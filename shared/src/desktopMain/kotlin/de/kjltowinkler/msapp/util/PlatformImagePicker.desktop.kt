package de.kjltowinkler.msapp.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
actual fun rememberPlatformImagePicker(
    onImagePicked: (bytes: ByteArray, mimeType: String) -> Unit
): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                try {
                    var selectedFile: File? = null
                    val showChooser = {
                        val chooser = JFileChooser().apply {
                            dialogTitle = "Profilbild auswählen"
                            isAcceptAllFileFilterUsed = true
                            fileFilter = FileNameExtensionFilter(
                                "Bilder (PNG, JPG, WebP)",
                                "png", "jpg", "jpeg", "webp"
                            )
                        }
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            selectedFile = chooser.selectedFile
                        }
                    }
                    if (SwingUtilities.isEventDispatchThread()) {
                        showChooser()
                    } else {
                        SwingUtilities.invokeAndWait(showChooser)
                    }
                    val file = selectedFile
                    if (file != null && file.exists() && file.isFile) {
                        val bytes = file.readBytes()
                        val ext = file.extension.lowercase()
                        val mimeType = when (ext) {
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            else -> "image/jpeg"
                        }
                        bytes to mimeType
                    } else null
                } catch (t: Throwable) {
                    t.printStackTrace()
                    null
                }
            }
            if (picked != null) {
                onImagePicked(picked.first, picked.second)
            }
        }
    }
}
