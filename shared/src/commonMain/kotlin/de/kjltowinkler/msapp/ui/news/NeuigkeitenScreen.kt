package de.kjltowinkler.msapp.ui.news

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kjltowinkler.msapp.data.backend.BackendApiClient
import de.kjltowinkler.msapp.data.news.CreateNewsRequest
import de.kjltowinkler.msapp.data.news.NewsItem
import de.kjltowinkler.msapp.data.news.NewsRepository
import de.kjltowinkler.msapp.ui.components.PredictiveBackContainer
import de.kjltowinkler.msapp.data.news.NewsType
import de.kjltowinkler.msapp.data.task.getCurrentEpochMillis
import de.kjltowinkler.msapp.theme.getQuicksandFontFamily
import de.kjltowinkler.msapp.ui.components.handCursor
import kotlinx.coroutines.launch
import merianschuleseligenstadtapp.shared.generated.resources.*
import org.jetbrains.compose.resources.painterResource

/**
 * Vollständige Neuigkeiten- & Event-Übersicht entsprechend den Figma-Vorlagen:
 * - `FigmaDesigns/mobile/neuigkeiten#few.png`
 * - `FigmaDesigns/mobile/neuigkeiten#fewup.png`
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NeuigkeitenScreen(
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
    forceSkeleton: Boolean = false,
    useMaterialYou: Boolean = true
) {
    val newsList by NewsRepository.newsFlow.collectAsState()
    val isLoading by NewsRepository.isLoading.collectAsState()
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToRefreshState()

    val headerBannerImageUrl = remember(newsList) {
        val targetArticle = newsList.firstOrNull {
            it.title.contains("Schubladen sind für Dinge da", ignoreCase = true) ||
                it.title.contains("Schubladen", ignoreCase = true)
        }
        targetArticle?.allImages?.getOrNull(1)
    }

    var selectedNewsItem by remember { mutableStateOf<NewsItem?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var contextMenuArticle by remember { mutableStateOf<NewsItem?>(null) }
    var editingArticle by remember { mutableStateOf<NewsItem?>(null) }
    var deletingArticle by remember { mutableStateOf<NewsItem?>(null) }

    val showSkeleton = forceSkeleton || (isLoading && newsList.isEmpty())

    AnimatedContent(
        targetState = showSkeleton,
        transitionSpec = {
            fadeIn(animationSpec = tween(250)) togetherWith fadeOut(animationSpec = tween(200))
        },
        label = "articles_skeleton_transition"
    ) { isSkeleton ->
        if (isSkeleton) {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                de.kjltowinkler.msapp.ui.components.AppLoadingIndicator()
            }
        } else {
            val isTeacherOrAdmin = remember {
                val user = BackendApiClient.currentUser
                val role = user?.role?.uppercase()
                role in listOf("TEACHER", "ADMIN", "LEHRER") ||
                    user?.username?.equals("admin", ignoreCase = true) == true
            }

            val featuredNews = remember(newsList) {
                val featured = newsList.filter { it.isFeatured || !it.imageUrl.isNullOrBlank() }
                if (featured.isNotEmpty()) featured else newsList.take(3)
            }

            val regularNews = remember(newsList, featuredNews) {
                newsList.filter { it !in featuredNews }
            }

            val latestDate = remember(newsList) {
                newsList.firstOrNull()?.dateText?.takeIf { it.isNotBlank() } ?: "Stand 21.11.2026"
            }

            val scrollState = rememberScrollState()
            val density = LocalDensity.current
            val bannerHeight = 236.dp
            val transitionDistance = with(density) { (bannerHeight - 64.dp).toPx() }
            val scrollProgress = if (transitionDistance > 0f) {
                (scrollState.value.toFloat() / transitionDistance).coerceIn(0f, 1f)
            } else 1f
            val titleAlpha = ((scrollProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val isScrolledPast = scrollProgress >= 0.85f

            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                PullToRefreshBox(
                    isRefreshing = isLoading,
                    onRefresh = { NewsRepository.loadNews(forceRefresh = true) },
                    state = pullState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.LoadingIndicator(
                            state = pullState,
                            isRefreshing = isLoading,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 64.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 1. Oberstes Bild (Hero-Banner: zweites Bild des Artikels "Schubladen sind für Dinge da, nicht für Menschen")
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(bannerHeight)
                                .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
                        ) {
                            if (headerBannerImageUrl != null) {
                                NewsImageView(
                                    imageUrl = headerBannerImageUrl,
                                    contentDescription = "Schul-Neuigkeiten Header",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Image(
                                    painter = painterResource(Res.drawable.news_header_banner),
                                    contentDescription = "Schul-Neuigkeiten Header",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }

                            // Subtiler Verlauf oben für Statusleiste / Zurück-Button
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(96.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.5f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }

                        // 2. Inhaltsbereich entsprechend `neuigkeiten#fewup.png` und `neuigkeiten#few.png`
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(modifier = Modifier.height(20.dp))

                            Text(
                                text = "Entdecke die neuesten\nNachrichten",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                lineHeight = 30.sp
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            // Datum-Chip: "Stand 21.11.2026"
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.padding(bottom = 20.dp)
                            ) {
                                Text(
                                    text = if (latestDate.startsWith("Stand")) latestDate else "Stand $latestDate",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }

                            // 1. Prominente Karten (Featured News)
                            featuredNews.forEach { item ->
                                FeaturedNewsCard(
                                    item = item,
                                    onClick = { selectedNewsItem = item },
                                    onLongClick = if (isTeacherOrAdmin) {
                                        { contextMenuArticle = item }
                                    } else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 16.dp)
                                )
                            }

                            // 2. Bereich "Weitere Neuigkeiten" aus `neuigkeiten#fewup.png`
                            if (regularNews.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = "Weitere Neuigkeiten",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp, horizontal = 4.dp)
                                )

                                regularNews.forEach { item ->
                                    CompactNewsCard(
                                        item = item,
                                        onClick = { selectedNewsItem = item },
                                        onLongClick = if (isTeacherOrAdmin) {
                                            { contextMenuArticle = item }
                                        } else null,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 10.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(32.dp))
                        }
                    }
                }

                // Fixierte TopAppBar, deren Titel "Das ist neu" (Quicksand) und Hintergrund
                // sanft eingeblendet werden, sobald das oberste Bild nach oben weggescrollt wird.
                TopAppBar(
                    title = {
                        Text(
                            text = "Das ist neu",
                            fontFamily = getQuicksandFontFamily(),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = titleAlpha),
                            modifier = Modifier.graphicsLayer { alpha = titleAlpha }
                        )
                    },
                    navigationIcon = {
                        Surface(
                            shape = CircleShape,
                            color = if (isScrolledPast) Color.Transparent else Color.Black.copy(alpha = 0.35f),
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(40.dp)
                        ) {
                            IconButton(
                                onClick = onBackClicked,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .handCursor()
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_arrow_back),
                                    contentDescription = "Zurück",
                                    tint = if (isScrolledPast) MaterialTheme.colorScheme.onSurface else Color.White
                                )
                            }
                        }
                    },
                    actions = {
                        if (isTeacherOrAdmin) {
                            Surface(
                                shape = CircleShape,
                                color = if (isScrolledPast) Color.Transparent else Color.Black.copy(alpha = 0.35f),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .size(40.dp)
                            ) {
                                IconButton(
                                    onClick = { showCreateDialog = true },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .handCursor()
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_add),
                                        contentDescription = "Beitrag erstellen",
                                        tint = if (isScrolledPast) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background.copy(alpha = scrollProgress),
                        scrolledContainerColor = MaterialTheme.colorScheme.background
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                )
            }
        }
    }

    // Vollständige Artikel-Seite für einen angeklickten Beitrag mit Karussell
    AnimatedVisibility(
        visible = selectedNewsItem != null,
        enter = slideInHorizontally(
            initialOffsetX = { it },
            animationSpec = tween(300, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(200)),
        exit = slideOutHorizontally(
            targetOffsetX = { it / 3 },
            animationSpec = tween(280, easing = FastOutSlowInEasing)
        ) + scaleOut(
            targetScale = 0.90f,
            animationSpec = tween(280, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(220))
    ) {
        selectedNewsItem?.let { item ->
            PredictiveBackContainer(
                enabled = true,
                onBack = { selectedNewsItem = null },
                modifier = Modifier.fillMaxSize()
            ) {
                NewsArticleScreen(
                    item = item,
                    articles = newsList,
                    onBackClicked = { selectedNewsItem = null },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    // Erstellen-Dialog für Lehrkräfte & Administratoren
    if (showCreateDialog) {
        CreateNewsDialog(
            onDismissRequest = { showCreateDialog = false },
            onSave = { request ->
                scope.launch {
                    NewsRepository.createNews(request)
                    showCreateDialog = false
                }
            }
        )
    }

    // Long-Press Admin-Menü für Artikel
    contextMenuArticle?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { contextMenuArticle = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                ListItem(
                    headlineContent = { Text("Artikel bearbeiten") },
                    leadingContent = {
                        Icon(
                            painter = painterResource(Res.drawable.ic_edit),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .handCursor()
                        .clickable {
                            editingArticle = target
                            contextMenuArticle = null
                        }
                )

                ListItem(
                    headlineContent = {
                        Text(if (target.isFeatured) "Aus Highlights entfernen" else "Als Highlight anpinnen")
                    },
                    leadingContent = {
                        Icon(
                            painter = painterResource(
                                if (target.isFeatured) Res.drawable.ic_star_filled else Res.drawable.ic_star_outline
                            ),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .handCursor()
                        .clickable {
                            val updated = target.copy(isFeatured = !target.isFeatured)
                            contextMenuArticle = null
                            scope.launch {
                                BackendApiClient.updateNews(updated)
                                NewsRepository.loadNews(forceRefresh = true)
                            }
                        }
                )

                ListItem(
                    headlineContent = {
                        Text("Artikel löschen", color = MaterialTheme.colorScheme.error)
                    },
                    leadingContent = {
                        Icon(
                            painter = painterResource(Res.drawable.ic_delete),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .handCursor()
                        .clickable {
                            deletingArticle = target
                            contextMenuArticle = null
                        }
                )
            }
        }
    }

    // Bearbeiten-Dialog für Admins
    editingArticle?.let { target ->
        var editTitle by remember(target.id) { mutableStateOf(target.title) }
        var editDesc by remember(target.id) { mutableStateOf(target.description) }
        var editDate by remember(target.id) { mutableStateOf(target.dateText) }
        var editType by remember(target.id) { mutableStateOf(target.type) }
        var editFeatured by remember(target.id) { mutableStateOf(target.isFeatured) }
        var isSaving by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSaving) editingArticle = null },
            title = { Text("Artikel bearbeiten") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Titel*") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editDate,
                        onValueChange = { editDate = it },
                        label = { Text("Datumstext") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NewsType.entries.forEach { t ->
                            FilterChip(
                                selected = editType == t,
                                onClick = { editType = t },
                                label = { Text(t.name, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { editDesc = it },
                        label = { Text("Beschreibung*") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = editFeatured, onCheckedChange = { editFeatured = it })
                        Text("Als Highlight anzeigen")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSaving && editTitle.isNotBlank() && editDesc.isNotBlank(),
                    onClick = {
                        isSaving = true
                        scope.launch {
                            BackendApiClient.updateNews(
                                target.copy(
                                    title = editTitle.trim(),
                                    description = editDesc.trim(),
                                    dateText = editDate.trim(),
                                    type = editType,
                                    isFeatured = editFeatured
                                )
                            )
                            NewsRepository.loadNews(forceRefresh = true)
                            isSaving = false
                            editingArticle = null
                        }
                    }
                ) {
                    Text(if (isSaving) "Speichere..." else "Speichern")
                }
            },
            dismissButton = {
                TextButton(enabled = !isSaving, onClick = { editingArticle = null }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    // Lösch-Bestätigung für Admins
    deletingArticle?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingArticle = null },
            title = { Text("Artikel löschen?") },
            text = { Text("Möchtest du „${target.title}“ wirklich unwiderruflich löschen?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        val idToDelete = target.id
                        deletingArticle = null
                        scope.launch {
                            BackendApiClient.deleteNews(idToDelete)
                            NewsRepository.loadNews(forceRefresh = true)
                        }
                    }
                ) { Text("Löschen") }
            },
            dismissButton = {
                TextButton(onClick = { deletingArticle = null }) { Text("Abbrechen") }
            }
        )
    }
}

/**
 * Große Bildkarte entsprechend `neuigkeiten#few.png`
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedNewsCard(
    item: NewsItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cardShape = de.kjltowinkler.msapp.theme.ExpressiveShapes.sectionContainer

    Card(
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .clip(cardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .handCursor()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Bild oben (alle 4 Ecken abgerundet entsprechend Design)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(cardShape)
            ) {
                NewsImageView(
                    imageUrl = item.imageUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            // Titel & Beschreibung unten
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = item.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = item.description,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp
                )
            }
        }
    }
}

/**
 * Kompakte Karte für "Weitere Neuigkeiten" mit Tag-Icon links entsprechend `neuigkeiten#fewup.png`
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactNewsCard(
    item: NewsItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cardShape = de.kjltowinkler.msapp.theme.ExpressiveShapes.squircle

    Card(
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .clip(cardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .handCursor()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Expressive Cookie8 Icon-Badge links
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(de.kjltowinkler.msapp.theme.ExpressiveShapes.Cookie8)
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_tag_label),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Text rechts
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            ) {
                Text(
                    text = item.title,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = item.description,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

/**
 * Detailansicht für einen Beitrag (ModalBottomSheet)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsDetailBottomSheet(
    item: NewsItem,
    onDismissRequest: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    NewsImageView(
                        imageUrl = item.imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                val tagText = when (item.type) {
                    NewsType.EVENT -> "Schul-Event"
                    NewsType.ANNOUNCEMENT -> "Ankündigung"
                    NewsType.NEWS -> "Neuigkeit"
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = tagText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (item.dateText.isNotBlank()) {
                    Text(
                        text = item.dateText,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = item.title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 28.sp
            )

            if (item.author.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Von: ${item.author}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = item.description,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 22.sp
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onDismissRequest,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Schließen", fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * Dialog zum Erstellen von Neuigkeiten aus der App heraus (für Admins & Lehrer)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateNewsDialog(
    onDismissRequest: () -> Unit,
    onSave: (CreateNewsRequest) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("21.11.2026") }
    var author by remember { mutableStateOf("Schulleitung") }
    var selectedType by remember { mutableStateOf(NewsType.NEWS) }
    var isFeatured by remember { mutableStateOf(true) }
    var selectedImagePreset by remember { mutableStateOf("res:news_stairs") }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = "Neuen Beitrag verfassen",
                fontWeight = FontWeight.Normal,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titel *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Beschreibung / Inhalt *") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Datum") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text("Autor") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isFeatured = !isFeatured }
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(
                        checked = isFeatured,
                        onCheckedChange = { isFeatured = it }
                    )
                    Text(
                        text = "Im Startseiten-Karussell anzeigen",
                        fontSize = 14.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank() && description.isNotBlank()) {
                        onSave(
                            CreateNewsRequest(
                                title = title.trim(),
                                description = description.trim(),
                                imageUrl = selectedImagePreset,
                                type = selectedType,
                                dateText = dateText.trim(),
                                timestamp = getCurrentEpochMillis(),
                                author = author.trim(),
                                isFeatured = isFeatured
                            )
                        )
                    }
                },
                enabled = title.isNotBlank() && description.isNotBlank()
            ) {
                Text("Veröffentlichen")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Abbrechen")
            }
        }
    )
}
