package de.kjltowinkler.msapp.ui.exams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.exam.ExamItem
import de.kjltowinkler.msapp.data.storage.PlatformStorage
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ExamCelebrationType {
    POSITIVE_GRADE,
    NEGATIVE_GRADE,
    EXAM_SURVIVED
}

data class ExamCelebrationEvent(
    val id: Long,
    val type: ExamCelebrationType,
    val title: String,
    val subtitle: String
)

enum class GradeSentiment {
    POSITIVE,
    NEGATIVE,
    NEUTRAL
}

/**
 * Bewertet eine eingegebene Note oder Punktzahl (Schulnoten 1–6 bzw. Oberstufe 0–15 Pkt.)
 * als positiv, negativ oder neutral.
 */
fun evaluateGradeSentiment(rawGrade: String): GradeSentiment {
    val normalized = rawGrade.trim().lowercase().replace(",", ".")
    if (normalized.isBlank()) return GradeSentiment.NEUTRAL

    if (normalized.contains("nicht bestanden") ||
        normalized.contains("ungenügend") ||
        normalized.contains("ungenuegend") ||
        normalized.contains("mangelhaft")
    ) {
        return GradeSentiment.NEGATIVE
    }
    if (normalized.contains("sehr gut") ||
        normalized.contains("gut") ||
        normalized.contains("befriedigend") ||
        normalized.contains("bestanden")
    ) {
        return GradeSentiment.POSITIVE
    }

    val isPoints = normalized.contains("pkt") || normalized.contains("punkt")
    val numericMatch = Regex("""\d+(?:\.\d+)?""").find(normalized)
    val value = numericMatch?.value?.toDoubleOrNull() ?: return GradeSentiment.NEUTRAL

    if (isPoints || value > 6.5) {
        return when {
            value >= 8.0 -> GradeSentiment.POSITIVE
            value < 5.0 -> GradeSentiment.NEGATIVE
            else -> GradeSentiment.NEUTRAL
        }
    }

    return when {
        value <= 3.5 -> GradeSentiment.POSITIVE
        value >= 4.5 || normalized.startsWith("4-") -> GradeSentiment.NEGATIVE
        else -> GradeSentiment.NEUTRAL
    }
}

fun buildGradeCelebrationEvent(grade: String, eventId: Long): ExamCelebrationEvent? {
    val clean = grade.trim()
    if (clean.isBlank()) return null
    return when (evaluateGradeSentiment(clean)) {
        GradeSentiment.POSITIVE -> ExamCelebrationEvent(
            id = eventId,
            type = ExamCelebrationType.POSITIVE_GRADE,
            title = "👍 Starke Leistung!",
            subtitle = "Note „$clean“ eingetragen – weiter so!"
        )
        GradeSentiment.NEGATIVE -> ExamCelebrationEvent(
            id = eventId,
            type = ExamCelebrationType.NEGATIVE_GRADE,
            title = "👎 Kopf hoch!",
            subtitle = "Note „$clean“ eingetragen – beim nächsten Mal klappt's!"
        )
        GradeSentiment.NEUTRAL -> ExamCelebrationEvent(
            id = eventId,
            type = ExamCelebrationType.POSITIVE_GRADE,
            title = "👏 Geschafft!",
            subtitle = "Note „$clean“ eingetragen."
        )
    }
}

private const val KEY_SURVIVED_CELEBRATED = "celebrated_survived_exams"

/**
 * Prüft einmalig pro vergangener Klausur, ob eine "Überstanden!"-Animation abgespielt werden soll.
 */
fun consumeNewlySurvivedExamEvent(
    exams: List<ExamItem>,
    todayIso: String,
    eventId: Long
): ExamCelebrationEvent? {
    val pastExams = exams.filter { !it.isArchived && it.date.isNotBlank() && it.date < todayIso }
    if (pastExams.isEmpty()) return null

    val json = Json { ignoreUnknownKeys = true }
    val celebratedIds = runCatching {
        val raw = PlatformStorage.getString(KEY_SURVIVED_CELEBRATED)
        if (!raw.isNullOrBlank()) json.decodeFromString<List<String>>(raw).toMutableSet() else mutableSetOf()
    }.getOrDefault(mutableSetOf())

    val newlySurvived = pastExams.filter { it.id !in celebratedIds }
    if (newlySurvived.isEmpty()) return null

    celebratedIds.addAll(newlySurvived.map { it.id })
    runCatching {
        PlatformStorage.setString(KEY_SURVIVED_CELEBRATED, json.encodeToString(celebratedIds.toList()))
    }

    val subtitle = if (newlySurvived.size == 1) {
        val exam = newlySurvived.first()
        "${exam.subject.ifBlank { exam.title }} liegt hinter dir – stark durchgehalten!"
    } else {
        "${newlySurvived.size} Klausuren liegen hinter dir – stark durchgehalten!"
    }

    return ExamCelebrationEvent(
        id = eventId,
        type = ExamCelebrationType.EXAM_SURVIVED,
        title = "🎉 Arbeit überstanden!",
        subtitle = subtitle
    )
}

private data class CelebrationParticle(
    val startXFraction: Float,
    val startYFraction: Float,
    val velocityX: Float,
    val velocityY: Float,
    val sizeDp: Float,
    val rotationSpeed: Float,
    val initialRotation: Float,
    val color: Color,
    val isCircle: Boolean
)

@Composable
fun ExamCelebrationOverlay(
    event: ExamCelebrationEvent?,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var visible by remember(event?.id) { mutableStateOf(event != null) }
    val progress = remember(event?.id) { Animatable(0f) }
    val shakeOffset = remember(event?.id) { Animatable(0f) }

    val particles = remember(event?.id) {
        if (event == null) {
            emptyList()
        } else {
            val rng = Random(event.id)
            val palette = when (event.type) {
                ExamCelebrationType.POSITIVE_GRADE -> listOf(
                    Color(0xFF4CAF50),
                    Color(0xFF81C784),
                    Color(0xFFFFD54F),
                    Color(0xFF4FC3F7),
                    Color(0xFFBA68C8)
                )
                ExamCelebrationType.EXAM_SURVIVED -> listOf(
                    Color(0xFFFFCA28),
                    Color(0xFF66BB6A),
                    Color(0xFF42A5F5),
                    Color(0xFFFF7043),
                    Color(0xFFAB47BC)
                )
                ExamCelebrationType.NEGATIVE_GRADE -> listOf(
                    Color(0xFFFF716C),
                    Color(0xFFE57373),
                    Color(0xFF90A4AE),
                    Color(0xFF78909C)
                )
            }
            List(56) {
                val angle = if (event.type == ExamCelebrationType.NEGATIVE_GRADE) {
                    (PI / 2.0 + (rng.nextFloat() - 0.5f) * 0.6f).toFloat()
                } else {
                    (-PI / 2.0 + (rng.nextFloat() - 0.5f) * 1.9f).toFloat()
                }
                val speed = if (event.type == ExamCelebrationType.NEGATIVE_GRADE) {
                    0.25f + rng.nextFloat() * 0.45f
                } else {
                    0.45f + rng.nextFloat() * 0.85f
                }
                CelebrationParticle(
                    startXFraction = if (event.type == ExamCelebrationType.NEGATIVE_GRADE) rng.nextFloat() else 0.5f + (rng.nextFloat() - 0.5f) * 0.35f,
                    startYFraction = if (event.type == ExamCelebrationType.NEGATIVE_GRADE) -0.05f - rng.nextFloat() * 0.2f else 0.42f,
                    velocityX = cos(angle) * speed,
                    velocityY = sin(angle) * speed,
                    sizeDp = 7f + rng.nextFloat() * 7f,
                    rotationSpeed = (rng.nextFloat() - 0.5f) * 540f,
                    initialRotation = rng.nextFloat() * 360f,
                    color = palette[rng.nextInt(palette.size)],
                    isCircle = rng.nextBoolean()
                )
            }
        }
    }

    LaunchedEffect(event?.id) {
        if (event == null) return@LaunchedEffect
        visible = true
        if (event.type == ExamCelebrationType.NEGATIVE_GRADE) {
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 480
                    0f at 0
                    -18f at 80
                    18f at 160
                    -12f at 240
                    12f at 320
                    -6f at 400
                    0f at 480
                }
            )
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = if (event.type == ExamCelebrationType.EXAM_SURVIVED) 3000 else 2500,
                easing = LinearEasing
            )
        )
        visible = false
        delay(220)
        onFinished()
    }

    if (event == null) return

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Partikel-Ebene (nicht blockierend für Klicks)
        if (visible) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val t = progress.value
                val gravity = if (event.type == ExamCelebrationType.NEGATIVE_GRADE) 0.55f else 1.15f
                val alpha = (1f - ((t - 0.65f).coerceAtLeast(0f) / 0.35f)).coerceIn(0f, 1f)

                particles.forEach { p ->
                    val px = (p.startXFraction + p.velocityX * t * 0.7f) * size.width
                    val py = (p.startYFraction + p.velocityY * t + 0.5f * gravity * t * t) * size.height
                    if (py in -60f..(size.height + 60f)) {
                        val sizePx = p.sizeDp.dp.toPx()
                        val rot = p.initialRotation + p.rotationSpeed * t
                        rotate(degrees = rot, pivot = Offset(px, py)) {
                            if (p.isCircle) {
                                drawCircle(
                                    color = p.color.copy(alpha = alpha),
                                    radius = sizePx * 0.5f,
                                    center = Offset(px, py)
                                )
                            } else {
                                drawRect(
                                    color = p.color.copy(alpha = alpha),
                                    topLeft = Offset(px - sizePx * 0.5f, py - sizePx * 0.3f),
                                    size = Size(sizePx, sizePx * 0.6f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Schwebendes Banner (nur bei "Arbeit überstanden!", kein Popup beim Noteneintrag)
        AnimatedVisibility(
            visible = visible && event.type == ExamCelebrationType.EXAM_SURVIVED,
            enter = scaleIn(
                initialScale = 0.75f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            ) + fadeIn(tween(180)),
            exit = scaleOut(targetScale = 0.9f, animationSpec = tween(200)) + fadeOut(tween(200))
        ) {
            val containerColor = when (event.type) {
                ExamCelebrationType.POSITIVE_GRADE -> MaterialTheme.colorScheme.primaryContainer
                ExamCelebrationType.EXAM_SURVIVED -> MaterialTheme.colorScheme.tertiaryContainer
                ExamCelebrationType.NEGATIVE_GRADE -> MaterialTheme.colorScheme.errorContainer
            }
            val contentColor = when (event.type) {
                ExamCelebrationType.POSITIVE_GRADE -> MaterialTheme.colorScheme.onPrimaryContainer
                ExamCelebrationType.EXAM_SURVIVED -> MaterialTheme.colorScheme.onTertiaryContainer
                ExamCelebrationType.NEGATIVE_GRADE -> MaterialTheme.colorScheme.onErrorContainer
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = containerColor,
                contentColor = contentColor,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .padding(horizontal = 28.dp)
                    .graphicsLayer { translationX = shakeOffset.value }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        visible = false
                        onFinished()
                    }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = event.title,
                        fontFamily = getQuicksandFontFamily(),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = event.subtitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = contentColor.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * Zeigt den Partikel-Effekt (Konfetti bzw. fallende negative Partikel + leichtes Wackeln)
 * direkt um den zugehörigen Klausuren-Eintrag in der Liste herum – ohne Popup.
 */
@Composable
fun ExamCardGradeEffect(
    sentiment: GradeSentiment?,
    triggerKey: Long,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val active = triggerKey > 0L && sentiment != null
    val progress = remember(triggerKey) { Animatable(0f) }
    val shakeOffset = remember(triggerKey) { Animatable(0f) }

    val particles = remember(triggerKey, sentiment) {
        if (!active || sentiment == null) {
            emptyList()
        } else {
            val rng = Random(triggerKey)
            val palette = if (sentiment == GradeSentiment.NEGATIVE) {
                listOf(
                    Color(0xFFFF716C),
                    Color(0xFFE57373),
                    Color(0xFF90A4AE),
                    Color(0xFF78909C)
                )
            } else {
                listOf(
                    Color(0xFF4CAF50),
                    Color(0xFF81C784),
                    Color(0xFFFFD54F),
                    Color(0xFF4FC3F7),
                    Color(0xFFBA68C8)
                )
            }
            List(42) { index ->
                val edge = index % 4
                val sx = when (edge) {
                    0 -> rng.nextFloat()
                    1 -> 1.02f
                    2 -> rng.nextFloat()
                    else -> -0.02f
                }
                val sy = when (edge) {
                    0 -> -0.05f
                    1 -> rng.nextFloat()
                    2 -> 1.05f
                    else -> rng.nextFloat()
                }
                val outAngle = when (edge) {
                    0 -> (-PI / 2.0 + (rng.nextFloat() - 0.5f) * 1.4).toFloat()
                    1 -> ((rng.nextFloat() - 0.5f) * 1.2).toFloat()
                    2 -> (PI / 2.0 + (rng.nextFloat() - 0.5f) * 1.4).toFloat()
                    else -> (PI + (rng.nextFloat() - 0.5f) * 1.2).toFloat()
                }
                val speed = if (sentiment == GradeSentiment.NEGATIVE) {
                    0.18f + rng.nextFloat() * 0.25f
                } else {
                    0.30f + rng.nextFloat() * 0.55f
                }
                CelebrationParticle(
                    startXFraction = sx,
                    startYFraction = sy,
                    velocityX = cos(outAngle) * speed,
                    velocityY = if (sentiment == GradeSentiment.NEGATIVE) 0.25f + rng.nextFloat() * 0.35f else sin(outAngle) * speed,
                    sizeDp = 6f + rng.nextFloat() * 6f,
                    rotationSpeed = (rng.nextFloat() - 0.5f) * 520f,
                    initialRotation = rng.nextFloat() * 360f,
                    color = palette[rng.nextInt(palette.size)],
                    isCircle = rng.nextBoolean()
                )
            }
        }
    }

    LaunchedEffect(triggerKey) {
        if (!active) return@LaunchedEffect
        if (sentiment == GradeSentiment.NEGATIVE) {
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 440
                    0f at 0
                    -14f at 70
                    14f at 140
                    -10f at 210
                    10f at 280
                    -5f at 360
                    0f at 440
                }
            )
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2000, easing = LinearEasing)
        )
        onFinished()
    }

    Box(
        modifier = modifier.graphicsLayer {
            translationX = shakeOffset.value
            clip = false
        }
    ) {
        content()

        if (active && progress.value < 1f) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { clip = false }
            ) {
                val t = progress.value
                val gravity = if (sentiment == GradeSentiment.NEGATIVE) 0.55f else 0.9f
                val alpha = (1f - ((t - 0.6f).coerceAtLeast(0f) / 0.4f)).coerceIn(0f, 1f)

                particles.forEach { p ->
                    val px = p.startXFraction * size.width + p.velocityX * t * size.width
                    val py = p.startYFraction * size.height + (p.velocityY * t + 0.5f * gravity * t * t) * size.height * 1.4f
                    val sizePx = p.sizeDp.dp.toPx()
                    val rot = p.initialRotation + p.rotationSpeed * t
                    rotate(degrees = rot, pivot = Offset(px, py)) {
                        if (p.isCircle) {
                            drawCircle(
                                color = p.color.copy(alpha = alpha),
                                radius = sizePx * 0.5f,
                                center = Offset(px, py)
                            )
                        } else {
                            drawRect(
                                color = p.color.copy(alpha = alpha),
                                topLeft = Offset(px - sizePx * 0.5f, py - sizePx * 0.3f),
                                size = Size(sizePx, sizePx * 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }
}
