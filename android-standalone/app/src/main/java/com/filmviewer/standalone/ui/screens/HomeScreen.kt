package com.filmviewer.standalone.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import kotlinx.coroutines.launch
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.model.HomeData
import com.filmviewer.standalone.data.model.TitleSummary
import com.filmviewer.standalone.data.network.FilmImageLoader
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.common.ContinueCard
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmFilterChip
import com.filmviewer.standalone.ui.common.PosterCard
import com.filmviewer.standalone.ui.common.TvHorizontalBringIntoViewSpec
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    onSelectFilter: (String) -> Unit,
    onRefreshSuggestions: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDetail: (Long, String) -> Unit,
    onPlayFeatured: (TitleSummary) -> Unit,
    onResumeContinue: (ContinueItem) -> Unit,
    onRetryDomain: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val watchNowFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var didInitialTvFocus by remember { mutableStateOf(false) }

    val featuredItem = state.homeData?.featured
    LaunchedEffect(featuredItem?.id, metrics.isTv) {
        if (metrics.isTv && featuredItem != null && !didInitialTvFocus) {
            didInitialTvFocus = true
            runCatching { watchNowFocus.requestFocus() }
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(state.mediaTypeFilter) {
        listState.scrollToItem(0)
    }

    val scrollToTopOnFocus = Modifier.onFocusChanged { focusState ->
        if (focusState.isFocused && metrics.isTv &&
            (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        ) {
            scope.launch { listState.animateScrollToItem(0) }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = if (metrics.isTv) 4.dp else 0.dp, bottom = if (metrics.isTv) 22.dp else 32.dp),
        verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 12.dp else 18.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Top filter & quick action bar
        item {
            val renderTopBar: @Composable () -> Unit = {
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = metrics.sidePadding,
                        vertical = if (metrics.isTv) 6.dp else 10.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilmFilterChip(
                            label = "Tutti i titoli",
                            selected = state.mediaTypeFilter == "all",
                            modifier = scrollToTopOnFocus,
                            onClick = { onSelectFilter("all") }
                        )
                    }
                    item {
                        FilmFilterChip(
                            label = "Film",
                            selected = state.mediaTypeFilter == "movie",
                            modifier = scrollToTopOnFocus,
                            onClick = { onSelectFilter("movie") }
                        )
                    }
                    item {
                        FilmFilterChip(
                            label = "Serie TV",
                            selected = state.mediaTypeFilter == "tv",
                            modifier = scrollToTopOnFocus,
                            onClick = { onSelectFilter("tv") }
                        )
                    }
                    item {
                        FilmActionButton(
                            label = "Nuovi suggerimenti",
                            icon = Icons.Default.Refresh,
                            primary = false,
                            modifier = scrollToTopOnFocus,
                            onClick = onRefreshSuggestions
                        )
                    }
                    if (metrics.isTv) {
                        item {
                            FilmActionButton(
                                label = "Cerca",
                                icon = Icons.Default.Search,
                                primary = false,
                                modifier = scrollToTopOnFocus,
                                onClick = onOpenSearch
                            )
                        }
                    }
                }
            }
            if (metrics.isTv) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides TvHorizontalBringIntoViewSpec) {
                    renderTopBar()
                }
            } else {
                renderTopBar()
            }
        }

        if (state.isHomeLoading && state.homeData != null) {
            item {
                LinearProgressIndicator(
                    color = pal.accent,
                    trackColor = pal.bgSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = metrics.sidePadding)
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
        }

        // Loading / Domain recovery banner
        if (state.isDiscoveringDomain || (state.isHomeLoading && state.homeData == null)) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metrics.heroHeight)
                        .padding(horizontal = metrics.sidePadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = pal.accent)
                        Text(
                            text = if (state.isDiscoveringDomain) {
                                state.domainStatusMessage.ifBlank { "Rilevamento automatico dominio..." }
                            } else {
                                "Caricamento catalogo streaming..."
                            },
                            color = pal.text2,
                            fontSize = metrics.bodySize
                        )
                    }
                }
            }
        }

        // Error state with one-click recovery
        if (!state.homeError.isNullOrBlank() && state.homeData == null && !state.isHomeLoading) {
            item {
                Surface(
                    color = pal.bgSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, pal.danger.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = metrics.sidePadding)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(22.dp)
                    ) {
                        Text("Connessione al catalogo non riuscita", color = pal.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(state.homeError, color = pal.text2, fontSize = 13.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilmActionButton(label = "Cerca dominio funzionante", icon = Icons.Default.Refresh, compact = metrics.isCompactWidth, onClick = onRetryDomain)
                            FilmActionButton(label = "Riprova", primary = false, compact = metrics.isCompactWidth, onClick = onRefreshSuggestions)
                        }
                    }
                }
            }
        }

        // Hero Spotlight ("In primo piano")
        val featured = state.homeData?.featured
        if (featured != null) {
            item {
                val heroCorner = if (metrics.isTv) 13.dp else 18.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = metrics.sidePadding)
                        .heightIn(min = metrics.heroHeight)
                        .clip(RoundedCornerShape(heroCorner))
                        .background(pal.bgSurface)
                ) {
                    if (featured.heroImage.isNotBlank()) {
                        val heroReq = remember(featured.heroImage) {
                            ImageRequest.Builder(ctx)
                                .data(featured.heroImage)
                                .size(Size.ORIGINAL)
                                .build()
                        }
                        AsyncImage(
                            model = heroReq,
                            imageLoader = FilmImageLoader.get(ctx),
                            contentDescription = featured.name,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.matchParentSize()
                        )
                    }

                    // Cinematic scrim left + bottom
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to pal.bgBase.copy(alpha = 0.90f),
                                    0.45f to pal.bgBase.copy(alpha = 0.52f),
                                    0.85f to Color.Transparent
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0.35f to Color.Transparent,
                                    1.0f to pal.bgBase.copy(alpha = 0.94f)
                                )
                            )
                    )

                    Column(
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = metrics.heroHeight)
                            .padding(if (metrics.isTv) 18.dp else if (metrics.isCompactWidth) 16.dp else 20.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 4.dp else 6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = pal.accent.copy(alpha = 0.28f),
                                border = BorderStroke(1.dp, pal.accent),
                                shape = RoundedCornerShape(if (metrics.isTv) 4.dp else 6.dp)
                            ) {
                                Text(
                                    text = "IN PRIMO PIANO · ${if (featured.isTv) "SERIE TV" else "FILM"}",
                                    color = pal.accentHover,
                                    fontSize = if (metrics.isTv) 8.5.sp else 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(
                                        horizontal = if (metrics.isTv) 7.dp else 10.dp,
                                        vertical = if (metrics.isTv) 2.5.dp else 4.dp
                                    )
                                )
                            }
                            if (featured.score.isNotBlank()) {
                                Text(
                                    text = "★ ${featured.score}",
                                    color = pal.yellow,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (metrics.isTv) 10.sp else 13.sp
                                )
                            }
                            if (featured.year.isNotBlank()) {
                                Text(featured.year, color = Color.White.copy(alpha = 0.85f), fontSize = if (metrics.isTv) 10.sp else 13.sp)
                            }
                        }
                        Spacer(Modifier.height(if (metrics.isTv) 6.dp else 10.dp))
                        Text(
                            text = featured.name,
                            color = Color.White,
                            fontSize = metrics.heroTitleSize,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (featured.plot.isNotBlank()) {
                            Spacer(Modifier.height(if (metrics.isTv) 4.dp else 6.dp))
                            Text(
                                text = featured.plot,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = metrics.bodySize,
                                maxLines = if (metrics.isTv) 2 else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(if (metrics.isTv) 0.62f else 0.98f)
                            )
                        }
                        val featuredContinue = state.continueWatching.firstOrNull { it.titleId == featured.id }
                        Spacer(Modifier.height(if (metrics.isTv) 8.dp else 12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 8.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 10.dp)
                        ) {
                            val primaryLabel = if (featuredContinue != null) {
                                if (featuredContinue.mediaType == "tv" && featuredContinue.season > 0) {
                                    "Continua a guardare · S%02dE%02d".format(featuredContinue.season, featuredContinue.episode)
                                } else {
                                    "Continua a guardare"
                                }
                            } else {
                                "Guarda Ora"
                            }
                            FilmActionButton(
                                label = primaryLabel,
                                icon = Icons.Default.PlayArrow,
                                compact = metrics.isCompactWidth,
                                onClick = {
                                    if (featuredContinue != null) {
                                        onResumeContinue(featuredContinue)
                                    } else {
                                        onPlayFeatured(featured)
                                    }
                                },
                                modifier = Modifier
                                    .focusRequester(watchNowFocus)
                                    .then(scrollToTopOnFocus)
                            )
                            FilmActionButton(
                                label = "Dettagli",
                                icon = Icons.Default.Info,
                                primary = false,
                                compact = metrics.isCompactWidth,
                                onClick = { onOpenDetail(featured.id, featured.slug) },
                                modifier = scrollToTopOnFocus
                            )
                        }
                    }
                }
            }
        }

        // Continue Watching Rail (scoped to active profile)
        if (state.continueWatching.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 10.dp)) {
                    Text(
                        text = "Continua a guardare",
                        color = pal.text,
                        fontSize = metrics.sectionTitleSize,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = metrics.sidePadding)
                    )
                    val renderCwRow: @Composable () -> Unit = {
                        LazyRow(
                            contentPadding = PaddingValues(
                                horizontal = metrics.sidePadding,
                                vertical = if (metrics.isTv) 4.dp else 8.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp)
                        ) {
                            items(state.continueWatching, key = { "${it.titleId}_${it.episodeId}" }) { cw ->
                                ContinueCard(
                                    item = cw,
                                    width = metrics.wideCardWidth,
                                    height = metrics.wideCardHeight,
                                    onResume = { onResumeContinue(cw) }
                                )
                            }
                        }
                    }
                    if (metrics.isTv) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvHorizontalBringIntoViewSpec) {
                            renderCwRow()
                        }
                    } else {
                        renderCwRow()
                    }
                }
            }
        }

        // Dynamic Catalog & Recommendation Shelves
        val shelves = state.homeData?.shelves.orEmpty()
        items(shelves, key = { it.key }) { shelf ->
            Column(verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 10.dp)) {
                Text(
                    text = shelf.label,
                    color = pal.text,
                    fontSize = metrics.sectionTitleSize,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = metrics.sidePadding)
                )
                val renderShelfRow: @Composable () -> Unit = {
                    LazyRow(
                        contentPadding = PaddingValues(
                            horizontal = metrics.sidePadding,
                            vertical = if (metrics.isTv) 4.dp else 8.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp)
                    ) {
                        items(shelf.items, key = { "${shelf.key}_${it.id}" }) { item ->
                            PosterCard(
                                item = item,
                                width = metrics.cardWidth,
                                height = metrics.cardHeight,
                                onClick = { onOpenDetail(item.id, item.slug) }
                            )
                        }
                    }
                }
                if (metrics.isTv) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides TvHorizontalBringIntoViewSpec) {
                        renderShelfRow()
                    }
                } else {
                    renderShelfRow()
                }
            }
        }
    }
}
