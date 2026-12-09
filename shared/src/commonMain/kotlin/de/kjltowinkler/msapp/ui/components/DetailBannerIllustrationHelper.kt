package de.kjltowinkler.msapp.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import merianschuleseligenstadtapp.shared.generated.resources.Res
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_arbeitslehre
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_biologie
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_chemie
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_deutsch
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_englisch
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_erdkunde
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_ethik
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_franzoesisch
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_geschichte
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_informatik
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_klassenstunde
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_kunst
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_latein
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_mathematik
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_musik
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_physik
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_politik_wirtschaft
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_religion
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_spanisch
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_sport
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_wpu
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_wpu_hauswirtschaft
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_wpu_naturwissenschaft
import merianschuleseligenstadtapp.shared.generated.resources.subject_bg_wpu_sozial_genial
import merianschuleseligenstadtapp.shared.generated.resources.substitution_bg_entfall
import merianschuleseligenstadtapp.shared.generated.resources.substitution_bg_stillbeschaeftigung
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

fun subjectIllustrationDrawable(subject: String): DrawableResource? =
    when (subject.trim().lowercase()) {
        "arbeitslehre", "al" -> Res.drawable.subject_bg_arbeitslehre
        "biologie", "bio", "bi" -> Res.drawable.subject_bg_biologie
        "chemie", "ch", "c" -> Res.drawable.subject_bg_chemie
        "deutsch", "de", "d" -> Res.drawable.subject_bg_deutsch
        "englisch", "en", "e" -> Res.drawable.subject_bg_englisch
        "erdkunde", "geografie", "geographie", "geo", "ek" -> Res.drawable.subject_bg_erdkunde
        "ethik", "eth" -> Res.drawable.subject_bg_ethik
        "französisch", "franzoesisch", "fr", "f" -> Res.drawable.subject_bg_franzoesisch
        "geschichte", "ge", "g" -> Res.drawable.subject_bg_geschichte
        "informatik", "info", "inf", "it" -> Res.drawable.subject_bg_informatik
        "klassenstunde", "kl" -> Res.drawable.subject_bg_klassenstunde
        "kunst", "ku" -> Res.drawable.subject_bg_kunst
        "latein", "la", "l" -> Res.drawable.subject_bg_latein
        "mathematik", "mathe", "ma", "m" -> Res.drawable.subject_bg_mathematik
        "musik", "mu" -> Res.drawable.subject_bg_musik
        "physik", "ph", "p" -> Res.drawable.subject_bg_physik
        "politik & wirtschaft", "politik und wirtschaft", "politik/wirtschaft", "powi", "pw", "po" -> Res.drawable.subject_bg_politik_wirtschaft
        "religion", "rel", "r", "ev. religion", "kath. religion", "evangelische religion", "katholische religion" -> Res.drawable.subject_bg_religion
        "spanisch", "spa", "s" -> Res.drawable.subject_bg_spanisch
        "sport", "spo", "sp" -> Res.drawable.subject_bg_sport
        "wpu", "wahlpflichtunterricht" -> Res.drawable.subject_bg_wpu
        "wpu hauswirtschaft", "hauswirtschaft", "hw" -> Res.drawable.subject_bg_wpu_hauswirtschaft
        "wpu naturwissenschaft", "wpu naturwissenschaften", "naturwissenschaft", "naturwissenschaften", "nawi" -> Res.drawable.subject_bg_wpu_naturwissenschaft
        "wpu sozial genial", "wpu sozialgenial", "sozial genial", "sozialgenial" -> Res.drawable.subject_bg_wpu_sozial_genial
        else -> {
            val normalized = subject.trim().lowercase()
            when {
                normalized.contains("hauswirtschaft") -> Res.drawable.subject_bg_wpu_hauswirtschaft
                normalized.contains("naturwissenschaft") || normalized.contains("nawi") -> Res.drawable.subject_bg_wpu_naturwissenschaft
                normalized.contains("sozial genial") || normalized.contains("sozialgenial") -> Res.drawable.subject_bg_wpu_sozial_genial
                normalized.startsWith("wpu") -> Res.drawable.subject_bg_wpu
                else -> null
            }
        }
    }

fun substitutionIllustrationDrawable(type: String, subject: String): DrawableResource? {
    val normalized = type.trim().lowercase()
    return when {
        normalized.contains("entfall") || normalized.contains("fällt aus") || normalized.contains("faellt aus") ->
            Res.drawable.substitution_bg_entfall
        normalized.contains("stillbeschäftigung") || normalized.contains("stillbeschaeftigung") || normalized.contains("stillarbeit") ->
            Res.drawable.substitution_bg_stillbeschaeftigung
        else -> subjectIllustrationDrawable(subject)
    }
}

@Composable
fun rememberSubjectIllustrationDrawable(vararg subjects: String): DrawableResource? {
    val key = subjects.joinToString("|")
    return remember(key) {
        subjects.firstNotNullOfOrNull { subjectIllustrationDrawable(it) }
    }
}

@Composable
fun rememberSubstitutionIllustrationDrawable(type: String, vararg subjects: String): DrawableResource? {
    val key = "$type|${subjects.joinToString("|")}"
    return remember(key) {
        substitutionIllustrationDrawable(type, "")
            ?: subjects.firstNotNullOfOrNull { subjectIllustrationDrawable(it) }
    }
}

/**
 * Dezentes 16:9 Header-Banner für Detail-BottomSheets mit weichem Fade nach unten
 * in die Hintergrundfarbe des Sheets.
 */
@Composable
fun DetailHeaderBanner(
    drawable: DrawableResource?,
    sheetBackgroundColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 124.dp
) {
    if (drawable == null) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
    ) {
        Image(
            painter = painterResource(drawable),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.08f),
                        0.55f to sheetBackgroundColor.copy(alpha = 0.35f),
                        1.0f to sheetBackgroundColor.copy(alpha = 0.94f)
                    )
                )
        )
    }
}
