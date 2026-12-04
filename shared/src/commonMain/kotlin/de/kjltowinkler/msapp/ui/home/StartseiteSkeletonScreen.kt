package de.kjltowinkler.msapp.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import de.kjltowinkler.msapp.ui.news.rememberArticlesShimmerBrush

/**
 * Schlichter Skeleton-Screen für die Startseite (Tab 0) mit groben Platzhalter-Formen
 * im Stil von `ArticlesSkeletonScreen`.
 */
@Composable
fun StartseiteSkeletonScreen(
    modifier: Modifier = Modifier,
    showSchoolWayCard: Boolean = true,
    useMaterialYou: Boolean = true
) {
    val shimmerBrush = rememberArticlesShimmerBrush(useMaterialYou = useMaterialYou)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Grober Header-Balken ("Das ist neu")
        Box(
            modifier = Modifier
                .width(140.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(shimmerBrush)
        )

        // 2. Grobes Karussell (Hero-Block + angeschnittener Folge-Block)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(shimmerBrush)
            )
        }

        // 3. Schlichter Trennbalken mit Punkt (wie im Artikel-Skeleton)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(14.dp)
                    .clip(CircleShape)
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(shimmerBrush)
            )
        }

        // 4. Grobe Fläche darunter (Schulweg-Karte als ein Block oder zwei Spalten)
        if (showSchoolWayCard) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(shimmerBrush)
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(280.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(shimmerBrush)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(280.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(shimmerBrush)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
