package de.kjltowinkler.msapp.util

import androidx.compose.ui.graphics.ImageBitmap

expect fun decodeBytesToImageBitmap(bytes: ByteArray): ImageBitmap?
