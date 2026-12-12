package com.filmviewer.standalone.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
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
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import kotlinx.coroutines.launch
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.model.EpisodeInfo
import com.filmviewer.standalone.data.model.TitleDetail
import com.filmviewer.standalone.data.network.FilmImageLoader
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmFilterChip
import com.filmviewer.standalone.ui.common.PosterCard
import com.filmviewer.standalone.ui.common.TvHorizontalBringIntoViewSpec
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun TitleDetailOverlay(
    detail: TitleDetail,
    continueItem: ContinueItem? = null,
    isFavorite: Boolean,
    isFollowed: Boolean,
    selectedSeason: Int,
    episodes: List<EpisodeInfo>,
    isEpisodesLoading: Boolean,
    onClose: () -> Unit,
    onPlayMovieOrFirstEpisode: () -> Unit,
    onPlayEpisode: (EpisodeInfo) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleFollow: () -> Unit,
    onRemoveContinue: () -> Unit = {},
    onOpenRelated: (Long, String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryFocus = remember { FocusRequester() }
    val detailListState = rememberLazyListState()
    val seasonScrollState = rememberScrollState()
    val seasonFocusRequesters = remember(detail.id, detail.seasons) {
        detail.seasons.associate { it.number to FocusRequester() }
    }

    LaunchedEffect(detail.id, metrics.isTv) {
        detailListState.scrollToItem(0)
        if (metrics.isTv) {
            runCatching { primaryFocus.requestFocus() }
            detailListState.scrollToItem(0)
        }
    }

    val scrollToTopOnFocus = Modifier.onFocusChanged { focusState ->
        if (focusState.isFocused && metrics.isTv &&
            (detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 0)
        ) {
            scope.launch { detailListState.animateScrollToItem(0) }
        }
    }
    val downToSelectedSeason = Modifier.focusProperties {
        if (detail.isTv && detail.seasons.isNotEmpty()) {
            down = seasonFocusRequesters[selectedSeason] ?: FocusRequester.Default
        }
    }

    val minHeaderHeight = if (metrics.isTv) 254.dp else if (metrics.isCompactLandscape) 250.dp else 330.dp

    Surface(color = pal.bgBase, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = detailListState,
            contentPadding = PaddingValues(bottom = if (metrics.isTv) 28.dp else 42.dp),
            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 12.dp else 20.dp),
            modifier = Modifier
                .fillMaxSize()
                .background(pal.bgBase)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
        // Backdrop + Main Metadata
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeaderHeight)
            ) {
                if (detail.backdropUrl.isNotBlank()) {
                    val backdropReq = remember(detail.backdropUrl) {
                        ImageRequest.Builder(ctx)
                            .data(detail.backdropUrl)
                            .size(Size.ORIGINAL)
                            .build()
                    }
                    AsyncImage(
                        model = backdropReq,
                        imageLoader = FilmImageLoader.get(ctx),
                        contentDescription = detail.name,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.matchParentSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to pal.bgBase.copy(alpha = 0.92f),
                                0.55f to pal.bgBase.copy(alpha = 0.65f),
                                1.0f to pal.bgBase.copy(alpha = 0.25f)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.25f to Color.Transparent,
                                1.0f to pal.bgBase
                            )
                        )
                )

                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = minHeaderHeight)
                        .padding(horizontal = metrics.sidePadding, vertical = if (metrics.isTv) 14.dp else 14.dp)
                ) {
                    FilmActionButton(
                        label = "Indietro",
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        primary = false,
                        compact = metrics.isCompactWidth,
                        modifier = scrollToTopOnFocus,
                        onClick = onClose
                    )

                    Spacer(Modifier.height(if (metrics.isTv) 12.dp else 22.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp)) {
                        Text(
                            text = detail.name,
                            color = Color.White,
                            fontSize = metrics.heroTitleSize,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 4.dp else 6.dp)
                        ) {
                            if (detail.score.isNotBlank()) {
                                BadgeTag("★ ${detail.score}", pal.yellow, isTv = metrics.isTv)
                            }
                            if (detail.year.isNotBlank()) {
                                BadgeTag(detail.year, pal.text2, isTv = metrics.isTv)
                            }
                            detail.runtimeMin?.let {
                                BadgeTag("${it} min", pal.text2, isTv = metrics.isTv)
                            }
                            if (detail.quality.isNotBlank()) {
                                BadgeTag(detail.quality, pal.accentHover, isTv = metrics.isTv)
                            }
                            detail.age?.let {
                                BadgeTag("${it}+", pal.text2, isTv = metrics.isTv)
                            }
                            detail.genres.take(4).forEach { g ->
                                BadgeTag(g, Color.White.copy(alpha = 0.9f), isTv = metrics.isTv)
                            }
                        }

                        if (detail.plot.isNotBlank()) {
                            Text(
                                text = detail.plot,
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = metrics.bodySize,
                                maxLines = if (metrics.isTv) 3 else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(if (metrics.isTv) 0.68f else 1f)
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp)
                        ) {
                            val primaryLabel = when {
                                continueItem != null && detail.isTv && continueItem.season > 0 ->
                                    "Continua a guardare · S%02dE%02d".format(continueItem.season, continueItem.episode)
                                continueItem != null ->
                                    "Continua a guardare"
                                detail.isTv ->
                                    "Guarda Episodio"
                                else ->
                                    "Guarda Ora"
                            }
                            FilmActionButton(
                                label = primaryLabel,
                                icon = Icons.Default.PlayArrow,
                                compact = metrics.isCompactWidth,
                                onClick = onPlayMovieOrFirstEpisode,
                                modifier = Modifier
                                    .focusRequester(primaryFocus)
                                    .then(scrollToTopOnFocus)
                                    .then(downToSelectedSeason)
                            )
                            if (continueItem != null) {
                                FilmActionButton(
                                    label = if (metrics.isCompactWidth) "Rimuovi" else "Rimuovi da Continua a guardare",
                                    icon = Icons.Default.Close,
                                    primary = false,
                                    compact = metrics.isCompactWidth,
                                    modifier = Modifier
                                        .then(scrollToTopOnFocus)
                                        .then(downToSelectedSeason),
                                    onClick = {
                                        onRemoveContinue()
                                        if (metrics.isTv) runCatching { primaryFocus.requestFocus() }
                                    }
                                )
                            }
                            FilmActionButton(
                                label = if (isFavorite) "Nei Preferiti" else if (metrics.isCompactWidth) "Preferiti" else "Aggiungi ai Preferiti",
                                icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                primary = false,
                                compact = metrics.isCompactWidth,
                                modifier = Modifier
                                    .then(scrollToTopOnFocus)
                                    .then(downToSelectedSeason),
                                onClick = onToggleFavorite
                            )
                            if (detail.isTv) {
                                FilmActionButton(
                                    label = if (isFollowed) "Serie Seguita" else "Segui Serie",
                                    icon = if (isFollowed) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    primary = false,
                                    compact = metrics.isCompactWidth,
                                    modifier = Modifier
                                        .then(scrollToTopOnFocus)
                                        .then(downToSelectedSeason),
                                    onClick = onToggleFollow
                                )
                            }
                            if (!detail.trailerUrl.isNullOrBlank()) {
                                FilmActionButton(
                                    label = "Trailer",
                                    icon = Icons.Default.SmartDisplay,
                                    primary = false,
                                    compact = metrics.isCompactWidth,
                                    modifier = Modifier
                                        .then(scrollToTopOnFocus)
                                        .then(downToSelectedSeason),
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(detail.trailerUrl)))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Cast & Directors
        if (detail.cast.isNotEmpty() || detail.directors.isNotEmpty()) {
            item {
                val metaTextSize = if (metrics.isTv) 9.5.sp else 13.sp
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(horizontal = metrics.sidePadding)
                ) {
                    if (detail.directors.isNotEmpty()) {
                        Text(
                            "Regia: ${detail.directors.joinToString(", ")}",
                            color = pal.text2,
                            fontSize = metaTextSize
                        )
                    }
                    if (detail.cast.isNotEmpty()) {
                        Text(
                            "Cast: ${detail.cast.take(8).joinToString(", ")}",
                            color = pal.textMuted,
                            fontSize = metaTextSize,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Seasons & Episodes
        if (detail.isTv && detail.seasons.isNotEmpty()) {
            item(key = "seasons_header") {
                Column(verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 8.dp else 12.dp)) {
                    Text(
                        text = "Stagioni ed Episodi",
                        color = pal.text,
                        fontSize = metrics.sectionTitleSize,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = metrics.sidePadding)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(seasonScrollState)
                            .padding(horizontal = metrics.sidePadding, vertical = if (metrics.isTv) 3.dp else 6.dp)
                    ) {
                        detail.seasons.forEach { s ->
                            val seasonReq = seasonFocusRequesters.getValue(s.number)
                            FilmFilterChip(
                                label = "Stagione ${s.number}",
                                selected = selectedSeason == s.number,
                                modifier = Modifier.focusRequester(seasonReq),
                                onClick = { onSelectSeason(s.number) }
                            )
                        }
                    }
                }
            }

            if (isEpisodesLoading) {
                item(key = "episodes_loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(90.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = pal.accent)
                    }
                }
            } else {
                itemsIndexed(episodes, key = { _, ep -> ep.id }) { idx, ep ->
                    val epModifier = Modifier
                        .padding(horizontal = metrics.sidePadding)
                        .then(
                            if (idx == 0) {
                                Modifier.focusProperties {
                                    up = seasonFocusRequesters[selectedSeason] ?: FocusRequester.Default
                                }
                            } else {
                                Modifier
                            }
                        )
                    EpisodeRowCard(
                        episode = ep,
                        compact = metrics.isCompactWidth,
                        isTv = metrics.isTv,
                        modifier = epModifier,
                        onPlay = { onPlayEpisode(ep) }
                    )
                }
            }
        }

        // Related Titles
        if (detail.related.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 10.dp)) {
                    Text(
                        text = "Titoli correlati",
                        color = pal.text,
                        fontSize = metrics.sectionTitleSize,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = metrics.sidePadding)
                    )
                    val renderRelated: @Composable () -> Unit = {
                        LazyRow(
                            contentPadding = PaddingValues(
                                horizontal = metrics.sidePadding,
                                vertical = if (metrics.isTv) 4.dp else 8.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp)
                        ) {
                            items(detail.related, key = { it.id }) { item ->
                                PosterCard(
                                    item = item,
                                    width = metrics.cardWidth,
                                    height = metrics.cardHeight,
                                    onClick = { onOpenRelated(item.id, item.slug) }
                                )
                            }
                        }
                    }
                    if (metrics.isTv) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvHorizontalBringIntoViewSpec) {
                            renderRelated()
                        }
                    } else {
                        renderRelated()
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun BadgeTag(text: String, tint: Color, isTv: Boolean = false) {
    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        shape = RoundedCornerShape(if (isTv) 4.dp else 6.dp)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = if (isTv) 9.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(
                horizontal = if (isTv) 6.dp else 8.dp,
                vertical = if (isTv) 2.dp else 3.dp
            )
        )
    }
}

@Composable
private fun EpisodeRowCard(
    episode: EpisodeInfo,
    compact: Boolean,
    isTv: Boolean = false,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val ctx = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val thumbW = when {
        compact -> 104.dp
        isTv -> 94.dp
        else -> 136.dp
    }
    val thumbH = when {
        compact -> 62.dp
        isTv -> 54.dp
        else -> 78.dp
    }
    val corner = if (isTv) 9.dp else 12.dp

    Surface(
        color = if (focused) pal.bgHover else pal.bgSurface,
        shape = RoundedCornerShape(corner),
        border = BorderStroke(if (focused) (if (isTv) 2.dp else 2.5.dp) else 1.dp, if (focused) pal.accentHover else pal.border),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .clickable(interactionSource = interaction, indication = null, onClick = onPlay)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact || isTv) 10.dp else 14.dp),
            modifier = Modifier.padding(if (compact) 10.dp else if (isTv) 8.dp else 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(thumbW)
                    .height(thumbH)
                    .clip(RoundedCornerShape(if (isTv) 6.dp else 8.dp))
                    .background(pal.bgRaised)
            ) {
                if (episode.coverUrl.isNotBlank()) {
                    val epImgReq = remember(episode.coverUrl) {
                        ImageRequest.Builder(ctx)
                            .data(episode.coverUrl)
                            .size(640, 360)
                            .scale(Scale.FIT)
                            .precision(Precision.INEXACT)
                            .build()
                    }
                    AsyncImage(
                        model = epImgReq,
                        imageLoader = FilmImageLoader.get(ctx),
                        contentDescription = episode.name,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (compact) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .align(Alignment.Center)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (episode.progressRatio > 0.02f) {
                    LinearProgressIndicator(
                        progress = { episode.progressRatio },
                        color = pal.accent,
                        trackColor = Color.Black.copy(alpha = 0.5f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (isTv) 3.dp else 4.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (isTv) 2.dp else 4.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "E%02d".format(episode.number),
                        color = pal.accentHover,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (isTv) 10.sp else 13.sp,
                        softWrap = false
                    )
                    Text(
                        text = episode.name,
                        color = pal.text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (isTv) 10.5.sp else if (compact) 13.5.sp else 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (episode.positionSec >= 5L && episode.progressRatio < 0.96f) {
                        val mins = (episode.positionSec / 60L).toInt()
                        Surface(
                            color = pal.accent.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = if (mins > 0) "Continua · ${mins}m" else "Continua",
                                color = pal.accentHover,
                                fontSize = if (isTv) 8.sp else 10.sp,
                                fontWeight = FontWeight.Bold,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    if (episode.durationMin > 0) {
                        Text(
                            "${episode.durationMin}m",
                            color = pal.textMuted,
                            fontSize = if (isTv) 9.sp else 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (episode.plot.isNotBlank()) {
                    Text(
                        text = episode.plot,
                        color = pal.text2,
                        fontSize = if (isTv) 9.sp else 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!compact) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Riproduci",
                    tint = if (focused) pal.accentHover else pal.text2,
                    modifier = Modifier.size(if (isTv) 20.dp else 28.dp)
                )
            }
        }
    }
}
