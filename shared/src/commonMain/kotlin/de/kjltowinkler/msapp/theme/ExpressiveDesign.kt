package de.kjltowinkler.msapp.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Material 3 Expressive Motion-Physics System.
 *
 * - Spatial springs drive movement, scale, position, and shape morphing with subtle natural bounce.
 * - Effects springs drive color, alpha, and elevation changes smoothly without overshoot.
 */
object ExpressiveMotion {
    fun <T> spatialFast() = spring<T>(
        dampingRatio = 0.65f,
        stiffness = 520f
    )

    fun <T> spatialDefault() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = 380f
    )

    fun <T> spatialSlow() = spring<T>(
        dampingRatio = 0.80f,
        stiffness = 210f
    )

    fun <T> effectsFast() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 620f
    )

    fun <T> effectsDefault() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f
    )
}

/**
 * Material 3 Expressive shape tokens & decorative shapes inspired by the 35-shape library.
 * Pure Compose Path implementations so they render identically on Android, Desktop, iOS & WasmJs.
 */
object ExpressiveShapes {
    val hero: RoundedCornerShape = RoundedCornerShape(32.dp)
    val sectionContainer: RoundedCornerShape = RoundedCornerShape(28.dp)
    val squircle: RoundedCornerShape = RoundedCornerShape(22.dp)
    val pill: RoundedCornerShape = RoundedCornerShape(50)
    val innerCompact: RoundedCornerShape = RoundedCornerShape(6.dp)

    /**
     * Returns a grouped list-item shape with large outer corners and tight inner corners
     * ("Contain content for emphasis": visually unites related items into a logical block).
     */
    fun groupedItem(
        index: Int,
        count: Int,
        outerRadius: Dp = 22.dp,
        innerRadius: Dp = 6.dp
    ): RoundedCornerShape {
        return when {
            count <= 1 -> RoundedCornerShape(outerRadius)
            index == 0 -> RoundedCornerShape(
                topStart = outerRadius,
                topEnd = outerRadius,
                bottomStart = innerRadius,
                bottomEnd = innerRadius
            )
            index == count - 1 -> RoundedCornerShape(
                topStart = innerRadius,
                topEnd = innerRadius,
                bottomStart = outerRadius,
                bottomEnd = outerRadius
            )
            else -> RoundedCornerShape(innerRadius)
        }
    }

    val Cookie8: Shape = ScallopPolygonShape(lobes = 8, amplitude = 0.11f)
    val Cookie12: Shape = ScallopPolygonShape(lobes = 12, amplitude = 0.08f)
    val SoftBurst: Shape = ScallopPolygonShape(lobes = 10, amplitude = 0.15f)
    val Clover4: Shape = ScallopPolygonShape(lobes = 4, amplitude = 0.22f, rotationDeg = 45f)
    val Sunny: Shape = ScallopPolygonShape(lobes = 16, amplitude = 0.065f)
    val Arch: Shape = ArchShape()
}

/**
 * Smooth polar-harmonic scalloped shape (Cookie / SoftBurst / Clover / Sunny).
 */
class ScallopPolygonShape(
    private val lobes: Int = 8,
    private val amplitude: Float = 0.10f,
    private val rotationDeg: Float = 0f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val maxRadius = min(cx, cy)
        val baseRadius = maxRadius / (1f + amplitude)
        val rotRad = rotationDeg * (PI / 180.0)
        val steps = maxOf(64, lobes * 10)

        val path = Path()
        for (i in 0..steps) {
            val theta = (2.0 * PI * i / steps) + rotRad
            val r = baseRadius * (1f + amplitude * cos(lobes * (theta - rotRad)).toFloat())
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * Expressive Arch shape: domed top, softly rounded flat bottom.
 */
class ArchShape(private val bottomCornerFraction: Float = 0.18f) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        val topR = w / 2f
        val botR = min(w, h) * bottomCornerFraction

        val path = Path().apply {
            moveTo(0f, topR.coerceAtMost(h - botR))
            cubicTo(
                0f, 0f,
                w, 0f,
                w, topR.coerceAtMost(h - botR)
            )
            lineTo(w, h - botR)
            quadraticTo(w, h, w - botR, h)
            lineTo(botR, h)
            quadraticTo(0f, h, 0f, h - botR)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Adds a fluid, spring-driven press scale effect without consuming click events.
 */
fun Modifier.expressivePressScale(
    pressedScale: Float = 0.94f
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = ExpressiveMotion.spatialFast(),
        label = "ExpressivePressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            while (true) {
                awaitPointerEventScope {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
        }
}
