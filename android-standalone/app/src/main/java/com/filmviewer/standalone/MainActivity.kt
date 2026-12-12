package com.filmviewer.standalone

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.filmviewer.standalone.data.jam.JamIncomingProposal
import com.filmviewer.standalone.data.jam.JamManager
import com.filmviewer.standalone.data.model.Profile
import com.filmviewer.standalone.ui.AppSection
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.MainViewModel
import com.filmviewer.standalone.ui.PendingJamPlayRequest
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.TvBringIntoViewSpec
import com.filmviewer.standalone.ui.common.parseHexColor
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.screens.FavoritesScreen
import com.filmviewer.standalone.ui.screens.HomeScreen
import com.filmviewer.standalone.ui.screens.JamScreen
import com.filmviewer.standalone.ui.screens.NotificationsScreen
import com.filmviewer.standalone.ui.screens.ProfileSelectorScreen
import com.filmviewer.standalone.ui.screens.SearchScreen
import com.filmviewer.standalone.ui.screens.SettingsScreen
import com.filmviewer.standalone.ui.screens.TitleDetailOverlay
import com.filmviewer.standalone.ui.theme.FilmViewerTheme
import com.filmviewer.standalone.ui.theme.LocalFilmPalette
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val state by vm.ui.collectAsState()
            val themeId = state.activeProfile?.theme ?: "default"

            FilmViewerTheme(themeId = themeId) {
                val pal = LocalFilmPalette.current
                LaunchedEffect(pal.isLight) {
                    val style = if (pal.isLight) {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                MainRoot(state = state, vm = vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshProfileScopedData()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainRoot(state: MainUiState, vm: MainViewModel) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val jam by JamManager.state.collectAsState()

    // Auto-clear transient toast
    LaunchedEffect(state.toastMessage) {
        if (!state.toastMessage.isNullOrBlank()) {
            delay(3_200L)
            vm.clearToast()
        }
    }

    // Back key handling: cancel loading -> close detail -> go to HOME -> switch profile picker
    val activeProfile = state.activeProfile
    BackHandler(enabled = activeProfile != null) {
        when {
            state.isPreparingStream || state.isDetailLoading -> vm.cancelPendingLoadings()
            state.selectedTitle != null -> vm.closeTitleDetail()
            state.activeSection != AppSection.HOME -> vm.navigateTo(AppSection.HOME)
            else -> vm.switchToProfilePicker()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(pal.bgBase)) {
        if (activeProfile == null) {
            ProfileSelectorScreen(
                profiles = state.profiles,
                onSelectProfile = { vm.selectProfile(it) },
                onCreateProfile = { name, color, parental, cb ->
                    vm.createProfile(name, color, parental, cb)
                }
            )
        } else {
            val showDetail = state.selectedTitle != null
            val useRail = metrics.useSideRail

            if (useRail) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    TvNavigationRail(
                        profile = activeProfile,
                        activeSection = state.activeSection,
                        unreadNotifications = state.unreadNotifications,
                        jamActive = jam.connected,
                        jamPeersCount = jam.peers.size,
                        width = metrics.railExpandedWidth,
                        isTv = metrics.isTv,
                        compactLandscape = metrics.isCompactLandscape,
                        onSelectSection = { vm.navigateTo(it) },
                        onSwitchProfile = { vm.switchToProfilePicker() }
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (metrics.isTv) {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                                SectionContent(state = state, vm = vm)
                            }
                        } else {
                            SectionContent(state = state, vm = vm)
                        }
                    }
                }
            } else {
                Scaffold(
                    containerColor = pal.bgBase,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    topBar = {
                        MobileTopBar(
                            profile = activeProfile,
                            domain = state.domain,
                            unreadNotifications = state.unreadNotifications,
                            onNotificationsClick = { vm.navigateTo(AppSection.NOTIFICATIONS) },
                            onProfileClick = { vm.switchToProfilePicker() }
                        )
                    },
                    bottomBar = {
                        if (!showDetail) {
                            MobileBottomBar(
                                isAdmin = activeProfile.isAdmin,
                                activeSection = state.activeSection,
                                jamActive = jam.connected,
                                onSelectSection = { vm.navigateTo(it) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        SectionContent(state = state, vm = vm)
                    }
                }
            }

            // Title detail overlay
            AnimatedVisibility(
                visible = showDetail,
                enter = fadeIn(androidx.compose.animation.core.tween(120)),
                exit = fadeOut(androidx.compose.animation.core.tween(120))
            ) {
                val detail = state.selectedTitle
                if (detail != null) {
                    val isFav = state.favorites.any { it.id == detail.id }
                    val isFol = state.followedSeries.any { it.titleId == detail.id }
                    val continueItem = state.continueWatching.firstOrNull { it.titleId == detail.id }
                    val renderDetail: @Composable () -> Unit = {
                        TitleDetailOverlay(
                            detail = detail,
                            continueItem = continueItem,
                            isFavorite = isFav,
                            isFollowed = isFol,
                            selectedSeason = state.selectedSeasonNumber,
                            episodes = state.selectedEpisodes,
                            isEpisodesLoading = state.isEpisodesLoading,
                            onClose = { vm.closeTitleDetail() },
                            onPlayMovieOrFirstEpisode = {
                                if (continueItem != null) {
                                    vm.playTitle(
                                        titleId = detail.id,
                                        slug = detail.slug,
                                        titleName = detail.name,
                                        mediaType = detail.type,
                                        posterUrl = continueItem.posterUrl.ifBlank { detail.backdropUrl.ifBlank { detail.posterUrl } },
                                        episodeId = continueItem.episodeId,
                                        season = continueItem.season,
                                        episode = continueItem.episode,
                                        episodeName = continueItem.episodeName,
                                        overrideResumeSec = continueItem.positionSec
                                    )
                                } else {
                                    val ep = state.selectedEpisodes.firstOrNull()
                                    vm.playTitle(
                                        titleId = detail.id,
                                        slug = detail.slug,
                                        titleName = detail.name,
                                        mediaType = detail.type,
                                        posterUrl = detail.backdropUrl.ifBlank { detail.posterUrl },
                                        episodeId = ep?.id ?: 0L,
                                        season = ep?.season ?: 0,
                                        episode = ep?.number ?: 0,
                                        episodeName = ep?.name.orEmpty()
                                    )
                                }
                            },
                            onPlayEpisode = { ep ->
                                vm.playTitle(
                                    titleId = detail.id,
                                    slug = detail.slug,
                                    titleName = detail.name,
                                    mediaType = "tv",
                                    posterUrl = ep.coverUrl.ifBlank { detail.backdropUrl }.ifBlank { detail.posterUrl },
                                    episodeId = ep.id,
                                    season = ep.season,
                                    episode = ep.number,
                                    episodeName = ep.name
                                )
                            },
                            onSelectSeason = { seasonNum ->
                                vm.loadSeasonEpisodes(detail.id, detail.slug, seasonNum)
                            },
                            onToggleFavorite = { vm.toggleFavorite(detail) },
                            onToggleFollow = { vm.toggleFollowSeries(detail) },
                            onRemoveContinue = { vm.removeContinueItem(detail.id) },
                            onOpenRelated = { id, slug -> vm.openTitleDetail(id, slug) }
                        )
                    }
                    if (metrics.isTv) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                            renderDetail()
                        }
                    } else {
                        renderDetail()
                    }
                }
            }
        }

        // Prompt when starting playback inside an active JAM with peers
        state.pendingJamPlayRequest?.let { req ->
            JamPlayPromptModal(
                request = req,
                isTv = metrics.isTv,
                onWatchParty = { vm.confirmJamWatchParty() },
                onWatchSolo = { vm.confirmJamWatchSolo() },
                onDismiss = { vm.dismissJamPlayPrompt() }
            )
        }

        // Global Watch Party incoming proposal from any peer
        if (activeProfile != null && state.pendingJamPlayRequest == null) {
            jam.incomingProposal?.let { proposal ->
                JamIncomingProposalModal(
                    proposal = proposal,
                    roomFormatted = jam.formattedRoomCode,
                    isTv = metrics.isTv,
                    onAccept = { vm.acceptAndJoinJamProposal() },
                    onReject = { vm.rejectJamProposal() }
                )
            }
        }

        // Loading overlay for detail or stream preparation
        if (state.isDetailLoading || state.isPreparingStream) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = pal.bgSurface,
                    shape = RoundedCornerShape(if (metrics.isTv) 12.dp else 16.dp),
                    border = BorderStroke(1.dp, pal.borderBright)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp),
                        modifier = Modifier.padding(
                            horizontal = if (metrics.isTv) 18.dp else 24.dp,
                            vertical = if (metrics.isTv) 12.dp else 18.dp
                        )
                    ) {
                        CircularProgressIndicator(color = pal.accent, modifier = Modifier.size(if (metrics.isTv) 20.dp else 26.dp))
                        Text(
                            text = if (state.isPreparingStream) "Avvio streaming in corso..." else "Caricamento scheda...",
                            color = pal.text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (metrics.isTv) 11.sp else 15.sp
                        )
                    }
                }
            }
        }

        // Toast pill
        val toastBottomPad = if (activeProfile == null || metrics.useSideRail || state.selectedTitle != null) 26.dp else 94.dp
        AnimatedVisibility(
            visible = !state.toastMessage.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = toastBottomPad)
        ) {
            Surface(
                color = pal.bgRaised,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, pal.accent),
                shadowElevation = 8.dp
            ) {
                Text(
                    text = state.toastMessage.orEmpty(),
                    color = pal.text,
                    fontSize = if (metrics.isTv) 10.sp else 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(
                        horizontal = if (metrics.isTv) 13.dp else 18.dp,
                        vertical = if (metrics.isTv) 7.dp else 10.dp
                    )
                )
            }
        }
    }
}

@Composable
private fun SectionContent(state: MainUiState, vm: MainViewModel) {
    when (state.activeSection) {
        AppSection.HOME -> HomeScreen(
            state = state,
            onSelectFilter = { vm.setMediaTypeFilter(it) },
            onRefreshSuggestions = { vm.loadHome() },
            onOpenSearch = { vm.navigateTo(AppSection.SEARCH) },
            onOpenDetail = { id, slug -> vm.openTitleDetail(id, slug) },
            onPlayFeatured = { feat ->
                vm.playTitle(
                    titleId = feat.id,
                    slug = feat.slug,
                    titleName = feat.name,
                    mediaType = feat.type,
                    posterUrl = feat.heroImage.ifBlank { feat.displayImage }
                )
            },
            onResumeContinue = { cw ->
                vm.playTitle(
                    titleId = cw.titleId,
                    slug = cw.slug,
                    titleName = cw.titleName,
                    mediaType = cw.mediaType,
                    posterUrl = cw.posterUrl,
                    episodeId = cw.episodeId,
                    season = cw.season,
                    episode = cw.episode,
                    episodeName = cw.episodeName,
                    overrideResumeSec = cw.positionSec
                )
            },
            onRetryDomain = { vm.ensureDomainAndLoadHome(forceRediscover = true) }
        )
        AppSection.SEARCH -> SearchScreen(
            state = state,
            onQueryChange = { vm.updateSearchQuery(it) },
            onTypeFilterChange = { vm.setSearchTypeFilter(it) },
            onSearch = { page -> vm.executeSearch(page) },
            onOpenDetail = { id, slug -> vm.openTitleDetail(id, slug) },
            onShowToast = { vm.showToast(it) }
        )
        AppSection.FAVORITES -> FavoritesScreen(
            state = state,
            onOpenDetail = { id, slug -> vm.openTitleDetail(id, slug) }
        )
        AppSection.JAM -> JamScreen(
            defaultNickname = state.activeProfile?.name ?: "Ospite",
            onOpenRemoteMedia = { id, slug -> vm.openTitleDetail(id, slug) },
            onShowToast = { vm.showToast(it) }
        )
        AppSection.NOTIFICATIONS -> NotificationsScreen(
            state = state,
            onOpenDetail = { id, slug -> vm.openTitleDetail(id, slug) }
        )
        AppSection.SETTINGS -> SettingsScreen(
            state = state,
            onSetManualDomain = { vm.setManualDomain(it) },
            onRediscoverDomain = { vm.ensureDomainAndLoadHome(forceRediscover = true) },
            onToggleAutoRecovery = { vm.toggleAutoRecovery(it) },
            onToggleAdmin = { id, makeAdmin -> vm.setProfileAdmin(id, makeAdmin) },
            onDeleteProfile = { id -> vm.deleteProfile(id) },
            onCreateProfile = { name, color, parental, cb -> vm.createProfile(name, color, parental, cb) },
            onSelectTheme = { vm.setTheme(it) }
        )
    }
}

@Composable
private fun TvNavigationRail(
    profile: Profile,
    activeSection: AppSection,
    unreadNotifications: Int,
    jamActive: Boolean,
    jamPeersCount: Int,
    width: androidx.compose.ui.unit.Dp,
    isTv: Boolean,
    compactLandscape: Boolean,
    onSelectSection: (AppSection) -> Unit,
    onSwitchProfile: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
    val vPad = when {
        isTv -> 12.dp
        compactLandscape -> 8.dp
        else -> 12.dp
    }
    val hPad = if (isTv || compactLandscape) 8.dp else 12.dp
    val compactItem = compactLandscape || isTv
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .background(pal.bgSurface)
            .focusGroup()
            .padding(horizontal = hPad, vertical = vPad)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(if (isTv) 3.dp else if (compactLandscape) 2.dp else 4.dp),
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
            if (!compactLandscape) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 7.dp else 10.dp),
                    modifier = Modifier.padding(
                        horizontal = if (isTv) 5.dp else 8.dp,
                        vertical = if (isTv) 3.dp else 4.dp
                    )
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.app_brand_icon),
                        contentDescription = "FilmViewer",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(if (isTv) 22.dp else 28.dp)
                    )
                    Text(
                        "FilmViewer",
                        color = pal.text,
                        fontSize = if (isTv) 12.5.sp else 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(if (isTv) 6.dp else 4.dp))
            }

            RailNavItem("Home", Icons.Default.Home, activeSection == AppSection.HOME, compact = compactItem, tvSmall = isTv) {
                onSelectSection(AppSection.HOME)
            }
            RailNavItem("Cerca", Icons.Default.Search, activeSection == AppSection.SEARCH, compact = compactItem, tvSmall = isTv) {
                onSelectSection(AppSection.SEARCH)
            }
            RailNavItem("Preferiti", Icons.Default.Favorite, activeSection == AppSection.FAVORITES, compact = compactItem, tvSmall = isTv) {
                onSelectSection(AppSection.FAVORITES)
            }
            RailNavItem(
                label = if (jamActive) "JAM (${jamPeersCount + 1})" else "JAM Party",
                icon = Icons.Default.Group,
                selected = activeSection == AppSection.JAM,
                badge = if (jamActive) "LIVE" else null,
                compact = compactItem,
                tvSmall = isTv
            ) {
                onSelectSection(AppSection.JAM)
            }
            RailNavItem(
                label = "Notifiche",
                icon = Icons.Default.Notifications,
                selected = activeSection == AppSection.NOTIFICATIONS,
                badge = if (unreadNotifications > 0) unreadNotifications.toString() else null,
                compact = compactItem,
                tvSmall = isTv
            ) {
                onSelectSection(AppSection.NOTIFICATIONS)
            }
            if (profile.isAdmin) {
                RailNavItem("Impostazioni", Icons.Default.Settings, activeSection == AppSection.SETTINGS, compact = compactItem, tvSmall = isTv) {
                    onSelectSection(AppSection.SETTINGS)
                }
            }
        }

        Spacer(Modifier.height(if (compactLandscape || isTv) 4.dp else 8.dp))

        // Bottom active profile switcher tile
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val tileCorner = if (isTv) 8.dp else 10.dp
        Surface(
            color = if (focused) pal.bgHover else pal.bgRaised,
            shape = RoundedCornerShape(tileCorner),
            border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) focusRingColor else pal.border),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(tileCorner))
                .clickable(interactionSource = interaction, indication = null, onClick = onSwitchProfile)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 8.dp),
                modifier = Modifier.padding(if (isTv || compactLandscape) 6.dp else 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isTv) 22.dp else if (compactLandscape) 26.dp else 32.dp)
                        .clip(CircleShape)
                        .background(parseHexColor(profile.avatarColor, pal.accent)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(profile.name.take(2).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (isTv || compactLandscape) 9.sp else 12.sp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(profile.name, color = pal.text, fontWeight = FontWeight.SemiBold, fontSize = if (isTv) 10.sp else if (compactLandscape) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!compactLandscape) {
                        Text(if (profile.isAdmin) "Admin · Cambia" else "Base · Cambia", color = pal.text2, fontSize = if (isTv) 8.5.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun RailNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badge: String? = null,
    compact: Boolean = false,
    tvSmall: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
    val corner = if (tvSmall) 8.dp else 10.dp

    Surface(
        color = when {
            focused -> pal.accentHover
            selected -> pal.accentMuted
            else -> Color.Transparent
        },
        shape = RoundedCornerShape(corner),
        border = if (focused) BorderStroke(if (tvSmall) 2.dp else 2.5.dp, focusRingColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (tvSmall) 8.dp else if (compact) 10.dp else 12.dp),
            modifier = Modifier.padding(
                horizontal = if (tvSmall) 8.dp else if (compact) 10.dp else 12.dp,
                vertical = if (tvSmall) 6.dp else if (compact) 6.dp else 10.dp
            )
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = when {
                    focused -> Color.White
                    selected -> pal.accentHover
                    else -> pal.text2
                },
                modifier = Modifier.size(if (tvSmall) 14.5.dp else if (compact) 18.dp else 20.dp)
            )
            Text(
                text = label,
                color = when {
                    focused -> Color.White
                    selected -> pal.text
                    else -> pal.text2
                },
                fontSize = if (tvSmall) 10.5.sp else if (compact) 13.sp else 14.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!badge.isNullOrBlank()) {
                Surface(color = pal.green, shape = RoundedCornerShape(if (tvSmall) 4.dp else 6.dp)) {
                    Text(
                        badge,
                        color = Color.Black,
                        fontSize = if (tvSmall) 8.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = if (tvSmall) 4.dp else 6.dp, vertical = if (tvSmall) 1.dp else 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileTopBar(
    profile: Profile,
    domain: String,
    unreadNotifications: Int,
    onNotificationsClick: () -> Unit,
    onProfileClick: () -> Unit
) {
    val pal = LocalFilmPalette.current
    Surface(color = pal.bgSurface) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_brand_icon),
                    contentDescription = "FilmViewer",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(26.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "FilmViewer",
                        color = pal.accentHover,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (domain.isNotBlank()) {
                        Text(
                            domain,
                            color = pal.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.clip(CircleShape).clickable(onClick = onNotificationsClick).padding(6.dp)) {
                    BadgedBox(
                        badge = {
                            if (unreadNotifications > 0) {
                                Badge { Text(unreadNotifications.toString()) }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Notifications, contentDescription = "Notifiche", tint = pal.text)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pal.bgRaised)
                        .clickable(onClick = onProfileClick)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(parseHexColor(profile.avatarColor, pal.accent)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(profile.name.take(1).uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        profile.name,
                        color = pal.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 104.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileBottomBar(
    isAdmin: Boolean,
    activeSection: AppSection,
    jamActive: Boolean,
    onSelectSection: (AppSection) -> Unit
) {
    val pal = LocalFilmPalette.current
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = pal.accentHover,
        selectedTextColor = pal.text,
        unselectedIconColor = pal.text2,
        unselectedTextColor = pal.text2,
        indicatorColor = pal.accentMuted
    )

    NavigationBar(containerColor = pal.bgSurface) {
        NavigationBarItem(
            selected = activeSection == AppSection.HOME,
            onClick = { onSelectSection(AppSection.HOME) },
            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
            label = { Text("Home", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            colors = navColors
        )
        NavigationBarItem(
            selected = activeSection == AppSection.SEARCH,
            onClick = { onSelectSection(AppSection.SEARCH) },
            icon = { Icon(Icons.Default.Search, contentDescription = "Cerca") },
            label = { Text("Cerca", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            colors = navColors
        )
        NavigationBarItem(
            selected = activeSection == AppSection.FAVORITES,
            onClick = { onSelectSection(AppSection.FAVORITES) },
            icon = { Icon(Icons.Default.Favorite, contentDescription = "Preferiti") },
            label = { Text("Preferiti", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            colors = navColors
        )
        NavigationBarItem(
            selected = activeSection == AppSection.JAM,
            onClick = { onSelectSection(AppSection.JAM) },
            icon = {
                BadgedBox(badge = { if (jamActive) Badge(containerColor = pal.green) }) {
                    Icon(Icons.Default.Group, contentDescription = "JAM")
                }
            },
            label = { Text("JAM", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            colors = navColors
        )
        if (isAdmin) {
            NavigationBarItem(
                selected = activeSection == AppSection.SETTINGS,
                onClick = { onSelectSection(AppSection.SETTINGS) },
                icon = { Icon(Icons.Default.Settings, contentDescription = "Impostazioni") },
                label = { Text("Admin", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                colors = navColors
            )
        }
    }
}

@Composable
private fun JamPlayPromptModal(
    request: PendingJamPlayRequest,
    isTv: Boolean,
    onWatchParty: () -> Unit,
    onWatchSolo: () -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val focusPrimary = remember { FocusRequester() }
    LaunchedEffect(request.titleId, request.episodeId) {
        runCatching { focusPrimary.requestFocus() }
    }
    BackHandler { onDismiss() }

    val epLabel = if (request.mediaType == "tv" && request.episode > 0) {
        val s = if (request.season > 0) request.season else 1
        val sStr = s.toString().padStart(2, '0')
        val eStr = request.episode.toString().padStart(2, '0')
        if (request.episodeName.isNotBlank()) "S${sStr}E${eStr} • ${request.episodeName}" else "S${sStr}E${eStr}"
    } else {
        if (request.mediaType == "tv") "Serie TV" else "Film"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(if (isTv) 20.dp else 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(if (isTv) 16.dp else 20.dp),
            border = BorderStroke(1.5.dp, pal.accent.copy(alpha = 0.7f)),
            shadowElevation = 24.dp,
            modifier = Modifier.widthIn(max = if (isTv) 440.dp else 460.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(if (isTv) 18.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = pal.accent.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, pal.accent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Group, contentDescription = null, tint = pal.accentHover, modifier = Modifier.size(if (isTv) 13.dp else 15.dp))
                            Text(
                                text = "JAM ATTIVA • ${request.peersCount} ${if (request.peersCount == 1) "amico" else "amici"}",
                                color = pal.accentHover,
                                fontSize = if (isTv) 9.sp else 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Text(
                    text = "Vuoi avviare un Watch Party?",
                    color = pal.text,
                    fontSize = if (isTv) 15.sp else 19.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (request.posterUrl.isNotBlank()) {
                        AsyncImage(
                            model = request.posterUrl,
                            contentDescription = request.titleName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = if (isTv) 50.dp else 64.dp, height = if (isTv) 70.dp else 90.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(pal.bgRaised)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = request.titleName,
                            color = pal.text,
                            fontSize = if (isTv) 13.sp else 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = epLabel,
                            color = pal.text2,
                            fontSize = if (isTv) 10.sp else 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Invieremo una richiesta agli altri nella stanza per partire tutti sincronizzati insieme.",
                            color = pal.textMuted,
                            fontSize = if (isTv) 10.sp else 12.sp,
                            lineHeight = if (isTv) 13.sp else 17.sp
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 7.dp else 9.dp)) {
                    FilmActionButton(
                        label = "Guarda Insieme (Watch Party)",
                        icon = Icons.Default.Group,
                        onClick = onWatchParty,
                        primary = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusPrimary)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilmActionButton(
                            label = "Solo io",
                            icon = Icons.Default.PlayArrow,
                            onClick = onWatchSolo,
                            primary = false,
                            modifier = Modifier.weight(1f)
                        )
                        FilmActionButton(
                            label = "Annulla",
                            icon = Icons.Default.Close,
                            onClick = onDismiss,
                            primary = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JamIncomingProposalModal(
    proposal: JamIncomingProposal,
    roomFormatted: String,
    isTv: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val focusAccept = remember { FocusRequester() }
    LaunchedEffect(proposal.proposalId) {
        runCatching { focusAccept.requestFocus() }
    }
    BackHandler { onReject() }

    val media = proposal.media
    val subLabel = if (media.type == "tv" && media.episodeNumber > 0) {
        val sStr = (if (media.season > 0) media.season else 1).toString().padStart(2, '0')
        val eStr = media.episodeNumber.toString().padStart(2, '0')
        if (media.episodeTitle.isNotBlank()) "Serie TV • S${sStr}E${eStr} — ${media.episodeTitle}" else "Serie TV • S${sStr}E${eStr}"
    } else if (media.type == "tv") {
        "Serie TV"
    } else {
        "Film"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.80f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(if (isTv) 20.dp else 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(if (isTv) 16.dp else 20.dp),
            border = BorderStroke(1.5.dp, pal.green.copy(alpha = 0.75f)),
            shadowElevation = 24.dp,
            modifier = Modifier.widthIn(max = if (isTv) 450.dp else 460.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(if (isTv) 18.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = pal.green.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, pal.green.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Group, contentDescription = null, tint = pal.green, modifier = Modifier.size(if (isTv) 13.dp else 15.dp))
                            Text(
                                text = "INVITO WATCH PARTY",
                                color = pal.green,
                                fontSize = if (isTv) 9.sp else 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (roomFormatted.isNotBlank()) {
                        Text(
                            text = "Stanza $roomFormatted",
                            color = pal.textMuted,
                            fontSize = if (isTv) 9.sp else 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = "${proposal.fromNickname} vuole iniziare la visione!",
                    color = pal.text,
                    fontSize = if (isTv) 14.sp else 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    color = pal.bgRaised,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, pal.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(if (isTv) 9.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (media.poster.isNotBlank()) {
                            AsyncImage(
                                model = media.poster,
                                contentDescription = media.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = if (isTv) 52.dp else 64.dp, height = if (isTv) 74.dp else 90.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(pal.bgSurface)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = media.title,
                                color = pal.text,
                                fontSize = if (isTv) 13.sp else 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subLabel,
                                color = pal.accentHover,
                                fontSize = if (isTv) 10.sp else 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Accettando, il player si preparerà in pausa finché tutti non saranno pronti.",
                                color = pal.textMuted,
                                fontSize = if (isTv) 9.sp else 11.sp,
                                lineHeight = if (isTv) 12.sp else 15.sp
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilmActionButton(
                        label = "Accetta e Guarda",
                        icon = Icons.Default.PlayArrow,
                        onClick = onAccept,
                        primary = true,
                        modifier = Modifier
                            .weight(1.35f)
                            .focusRequester(focusAccept)
                    )
                    FilmActionButton(
                        label = "Rifiuta",
                        icon = Icons.Default.Close,
                        onClick = onReject,
                        primary = false,
                        modifier = Modifier.weight(0.9f)
                    )
                }
            }
        }
    }
}
