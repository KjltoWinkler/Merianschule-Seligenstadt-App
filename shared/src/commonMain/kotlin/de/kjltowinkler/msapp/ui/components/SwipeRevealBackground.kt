package de.kjltowinkler.msapp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SwipeRevealAction(
    val backgroundColor: Color,
    val iconPainter: Painter,
    val iconTint: Color,
    val contentDescription: String,
    val animateOut: Boolean = true,
    val onAction: () -> Unit
)

/**
 * Einheitlicher Swipe-to-Reveal-Container (wie im Benachrichtigungs-Screen):
 * - 70 %-Schwellenwert inkl. Wurf-Geste (Fling)
 * - Aktion wird erst ausgeführt, wenn der Nutzer den Bildschirm loslässt
 * - Haptisches Feedback beim Erreichen des Schwellenwerts
 * - Gleitet bei `animateOut = true` vollständig aus dem Bild und schrumpft per `AnimatedVisibility`
 */
@Composable
fun SwipeRevealItem(
    itemKey: Any,
    backgroundColor: Color,
    iconPainter: Painter,
    iconTint: Color,
    iconContentDescription: String,
    onAction: () -> Unit,
    animateOutOnAction: Boolean = true,
    enableStartToEnd: Boolean = true,
    enableEndToStart: Boolean = true,
    startToEndAction: SwipeRevealAction? = null,
    endToStartAction: SwipeRevealAction? = null,
    modifier: Modifier = Modifier,
    backgroundModifier: Modifier = Modifier.fillMaxSize(),
    onDragActiveChange: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val defaultAction = SwipeRevealAction(
        backgroundColor = backgroundColor,
        iconPainter = iconPainter,
        iconTint = iconTint,
        contentDescription = iconContentDescription,
        animateOut = animateOutOnAction,
        onAction = onAction
    )
    val currentStartToEndAction by rememberUpdatedState(startToEndAction ?: defaultAction)
    val currentEndToStartAction by rememberUpdatedState(endToStartAction ?: defaultAction)
    val currentOnDragActiveChange by rememberUpdatedState(onDragActiveChange)

    var isItemLeaving by remember(itemKey) { mutableStateOf(false) }
    var actionTriggered by remember(itemKey) { mutableStateOf(false) }
    var hasHapticClicked by remember(itemKey) { mutableStateOf(false) }
    var latestOffset by remember(itemKey) { mutableFloatStateOf(0f) }
    var isPointerPressed by remember(itemKey) { mutableStateOf(false) }

    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * 0.70f },
        confirmValueChange = { dismissValue ->
            val resolvedAction = when {
                enableStartToEnd && dismissValue == SwipeToDismissBoxValue.StartToEnd -> currentStartToEndAction
                enableEndToStart && dismissValue == SwipeToDismissBoxValue.EndToStart -> currentEndToStartAction
                else -> null
            }
            if (resolvedAction != null && !isPointerPressed && !actionTriggered) {
                actionTriggered = true
                currentOnDragActiveChange?.invoke(false)
                if (resolvedAction.animateOut) {
                    coroutineScope.launch {
                        delay(150)
                        isItemLeaving = true
                        delay(220)
                        resolvedAction.onAction()
                    }
                    true
                } else {
                    resolvedAction.onAction()
                    coroutineScope.launch {
                        delay(350)
                        actionTriggered = false
                    }
                    false
                }
            } else {
                currentOnDragActiveChange?.invoke(false)
                false
            }
        }
    )

    DisposableEffect(itemKey) {
        onDispose {
            currentOnDragActiveChange?.invoke(false)
        }
    }

    LaunchedEffect(dismissState, actionTriggered) {
        if (currentOnDragActiveChange == null) return@LaunchedEffect
        snapshotFlow {
            if (actionTriggered) {
                0f
            } else {
                try {
                    dismissState.requireOffset()
                } catch (_: Exception) {
                    0f
                }
            }
        }.collect { offset ->
            val wasDragging = latestOffset != 0f
            val isDragging = !actionTriggered && kotlin.math.abs(offset) > 0.5f
            latestOffset = if (isDragging) offset else 0f
            if (wasDragging != isDragging) {
                currentOnDragActiveChange?.invoke(isDragging)
            }
        }
    }

    val isThresholdReached =
        (enableStartToEnd && dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd) ||
            (enableEndToStart && dismissState.targetValue == SwipeToDismissBoxValue.EndToStart)

    LaunchedEffect(isThresholdReached) {
        if (isThresholdReached && !hasHapticClicked) {
            hasHapticClicked = true
            try {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            } catch (_: Throwable) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        } else if (!isThresholdReached) {
            hasHapticClicked = false
        }
    }

    AnimatedVisibility(
        visible = !isItemLeaving,
        enter = expandVertically(
            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 250)),
        exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(animationSpec = tween(220))
    ) {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = enableStartToEnd,
            enableDismissFromEndToStart = enableEndToStart,
            modifier = modifier.pointerInput(itemKey) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        isPointerPressed = event.changes.any { it.pressed }
                    }
                }
            },
            backgroundContent = {
                val bgAction = when (dismissState.dismissDirection) {
                    SwipeToDismissBoxValue.StartToEnd -> currentStartToEndAction
                    SwipeToDismissBoxValue.EndToStart -> currentEndToStartAction
                    SwipeToDismissBoxValue.Settled -> defaultAction
                }
                SwipeRevealBackground(
                    dismissState = dismissState,
                    backgroundColor = bgAction.backgroundColor,
                    iconPainter = bgAction.iconPainter,
                    iconTint = bgAction.iconTint,
                    iconContentDescription = bgAction.contentDescription,
                    modifier = backgroundModifier
                )
            }
        ) {
            content()
        }
    }
}

/**
 * Swipe-to-Reveal-Hintergrund, dessen Breite dynamisch dem freigelegten Bereich folgt,
 * sodass alle vier Ecken (auch die an den verschobenen Eintrag angrenzenden) sauber abgerundet sind.
 */
@Composable
fun SwipeRevealBackground(
    dismissState: SwipeToDismissBoxState,
    backgroundColor: Color,
    iconPainter: Painter,
    iconTint: Color,
    iconContentDescription: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    gapToCard: Dp = 6.dp
) {
    val direction = dismissState.dismissDirection
    if (direction == SwipeToDismissBoxValue.Settled) return

    val density = LocalDensity.current
    val rawOffsetPx by remember(dismissState) {
        derivedStateOf {
            try {
                kotlin.math.abs(dismissState.requireOffset())
            } catch (_: Exception) {
                0f
            }
        }
    }

    val gapPx = with(density) { gapToCard.toPx() }
    val revealedWidthDp = with(density) { (rawOffsetPx - gapPx).coerceAtLeast(0f).toDp() }
    if (revealedWidthDp <= 0.dp) return

    val progress = dismissState.progress
    val iconScale = (progress * 1.25f).coerceIn(0.6f, 1.15f)
    val iconAlpha = (progress * 2.5f).coerceIn(0f, 1f)

    val boxAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
        Alignment.CenterStart
    } else {
        Alignment.CenterEnd
    }

    Box(
        modifier = modifier,
        contentAlignment = boxAlignment
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(revealedWidthDp)
                .clip(CircleShape)
                .background(backgroundColor)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (revealedWidthDp >= 28.dp) {
                Icon(
                    painter = iconPainter,
                    contentDescription = iconContentDescription,
                    tint = iconTint,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                            alpha = iconAlpha
                        }
                )
            }
        }
    }
}
