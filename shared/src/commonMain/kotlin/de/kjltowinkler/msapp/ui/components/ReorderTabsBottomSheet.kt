package de.kjltowinkler.msapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.ic_arrow_circle_right
import merianschuleseligenstadtapp.shared.generated.resources.ic_drag_indicator
import merianschuleseligenstadtapp.shared.generated.resources.ic_star_filled
import org.jetbrains.compose.resources.painterResource

fun <T : Enum<T>> loadEnumTabOrder(
    storageKey: String,
    defaultOrder: List<T>
): List<T> {
    val raw = PlatformStorage.getString(storageKey)
    if (raw.isNullOrBlank()) return defaultOrder
    val parsed = raw.split(",")
        .mapNotNull { name -> defaultOrder.firstOrNull { it.name == name.trim() } }
        .distinct()
    val missing = defaultOrder.filter { it !in parsed }
    return (parsed + missing).ifEmpty { defaultOrder }
}

fun <T : Enum<T>> saveEnumTabOrder(
    storageKey: String,
    order: List<T>
) {
    try {
        PlatformStorage.setString(
            storageKey,
            order.joinToString(",") { it.name }
        )
    } catch (_: Throwable) {}
}

/**
 * Wiederverwendbares BottomSheet zum Neu-Anordnen von Tabs per Drag-and-Drop
 * (wie ReorderListsBottomSheet im Aufgaben-Screen).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ReorderTabsBottomSheet(
    currentOrder: List<T>,
    tabKey: (T) -> String,
    tabLabel: (T) -> String,
    tabHasStar: (T) -> Boolean = { false },
    onOrderChanged: (List<T>) -> Unit,
    onDismissRequest: () -> Unit,
    onSelectTab: (T) -> Unit,
    useMaterialYou: Boolean = true,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val sheetContainerColor = if (useMaterialYou) colorScheme.surfaceContainerLow else Color(0xFF141914)
    val brickBackgroundColor = if (useMaterialYou) colorScheme.surfaceContainer else Color(0xFF1E241E)
    val dragHandleColor = if (useMaterialYou) colorScheme.onSurfaceVariant.copy(alpha = 0.4f) else Color(0xFF5E655C)
    val textColor = if (useMaterialYou) colorScheme.onSurface else Color(0xFFE4EDE0)

    var tabs by remember { mutableStateOf(currentOrder) }
    var isClosing by remember { mutableStateOf(false) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val itemHeights = remember { mutableStateMapOf<String, Float>() }

    LaunchedEffect(currentOrder) {
        if (draggedKey == null) {
            tabs = currentOrder
        }
    }

    fun closeWithAction(action: () -> Unit) {
        if (isClosing) return
        isClosing = true
        coroutineScope.launch {
            try {
                sheetState.hide()
            } finally {
                onDismissRequest()
                action()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isClosing) {
                onDismissRequest()
            }
        },
        sheetState = sheetState,
        containerColor = sheetContainerColor,
        contentColor = textColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(dragHandleColor)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 36.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Tabs neu anordnen",
                fontFamily = getQuicksandFontFamily(),
                fontSize = 22.sp,
                fontWeight = FontWeight.Normal,
                color = textColor
            )

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tabs.forEachIndexed { index, tab ->
                    val itemKey = tabKey(tab)
                    key(itemKey) {
                        val isBeingDragged = draggedKey == itemKey

                        val shape = when {
                            isBeingDragged -> RoundedCornerShape(16.dp)
                            tabs.size == 1 -> RoundedCornerShape(16.dp)
                            index == 0 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                            index == tabs.lastIndex -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
                            else -> RoundedCornerShape(4.dp)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isBeingDragged) 10f else 1f)
                                .graphicsLayer {
                                    if (isBeingDragged) {
                                        translationY = dragOffsetY
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                    }
                                }
                                .shadow(
                                    elevation = if (isBeingDragged) 8.dp else 0.dp,
                                    shape = shape
                                )
                                .clip(shape)
                                .background(
                                    if (isBeingDragged) brickBackgroundColor.copy(alpha = 0.95f)
                                    else brickBackgroundColor
                                )
                                .onGloballyPositioned { coordinates ->
                                    itemHeights[itemKey] = coordinates.size.height.toFloat()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .handCursor()
                                    .pointerInput(itemKey) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggedKey = itemKey
                                                dragOffsetY = 0f
                                                try {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                } catch (_: Exception) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val currentDragKey = draggedKey ?: return@detectDragGestures
                                                if (currentDragKey != itemKey) return@detectDragGestures
                                                dragOffsetY += dragAmount.y

                                                var currentTabs = tabs
                                                var currentIndex = currentTabs.indexOfFirst { tabKey(it) == currentDragKey }
                                                if (currentIndex == -1) return@detectDragGestures

                                                val defaultHeightPx = with(density) { 56.dp.toPx() }
                                                val spacingPx = with(density) { 2.dp.toPx() }

                                                var reordered = false
                                                while (true) {
                                                    if (currentIndex < currentTabs.lastIndex) {
                                                        val targetTab = currentTabs[currentIndex + 1]
                                                        val targetHeight = itemHeights[tabKey(targetTab)] ?: defaultHeightPx
                                                        val delta = targetHeight + spacingPx
                                                        if (dragOffsetY > delta * 0.6f) {
                                                            val mutable = currentTabs.toMutableList()
                                                            val tmp = mutable[currentIndex]
                                                            mutable[currentIndex] = mutable[currentIndex + 1]
                                                            mutable[currentIndex + 1] = tmp
                                                            currentTabs = mutable
                                                            currentIndex++
                                                            dragOffsetY -= delta
                                                            reordered = true
                                                            continue
                                                        }
                                                    }
                                                    if (currentIndex > 0) {
                                                        val targetTab = currentTabs[currentIndex - 1]
                                                        val targetHeight = itemHeights[tabKey(targetTab)] ?: defaultHeightPx
                                                        val delta = targetHeight + spacingPx
                                                        if (dragOffsetY < -delta * 0.6f) {
                                                            val mutable = currentTabs.toMutableList()
                                                            val tmp = mutable[currentIndex]
                                                            mutable[currentIndex] = mutable[currentIndex - 1]
                                                            mutable[currentIndex - 1] = tmp
                                                            currentTabs = mutable
                                                            currentIndex--
                                                            dragOffsetY += delta
                                                            reordered = true
                                                            continue
                                                        }
                                                    }
                                                    break
                                                }

                                                if (reordered) {
                                                    tabs = currentTabs
                                                    onOrderChanged(currentTabs)
                                                    try {
                                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    } catch (_: Exception) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                draggedKey = null
                                                dragOffsetY = 0f
                                                onOrderChanged(tabs)
                                            },
                                            onDragCancel = {
                                                draggedKey = null
                                                dragOffsetY = 0f
                                                onOrderChanged(tabs)
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_drag_indicator),
                                    contentDescription = "Tab verschieben",
                                    tint = textColor.copy(alpha = 0.7f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        closeWithAction { onSelectTab(tab) }
                                    }
                                    .handCursor()
                            ) {
                                if (tabHasStar(tab)) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_star_filled),
                                        contentDescription = null,
                                        tint = textColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = tabLabel(tab),
                                    fontFamily = getQuicksandFontFamily(),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                            }

                            IconButton(
                                onClick = {
                                    closeWithAction { onSelectTab(tab) }
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .handCursor()
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_arrow_circle_right),
                                    contentDescription = "${tabLabel(tab)} öffnen",
                                    tint = textColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
