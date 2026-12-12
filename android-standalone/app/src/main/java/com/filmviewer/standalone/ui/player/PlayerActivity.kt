package com.filmviewer.standalone.ui.player

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.filmviewer.standalone.data.db.AppDatabase
import com.filmviewer.standalone.data.jam.JamActiveParty
import com.filmviewer.standalone.data.jam.JamCommand
import com.filmviewer.standalone.data.jam.JamManager
import com.filmviewer.standalone.data.jam.JamParticipantStatus
import com.filmviewer.standalone.data.jam.JamRemoteMedia
import com.filmviewer.standalone.data.jam.JamUiState
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.network.CloudflareCookieHelper
import com.filmviewer.standalone.data.network.SharedNetwork
import com.filmviewer.standalone.data.network.StreamingClient
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.FilmViewerTheme
import com.filmviewer.standalone.ui.theme.LocalFilmPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

data class TrackOption(
    val id: String,
    val label: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val selected: Boolean
)

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PLAYLIST_URL = "playlist_url"
        const val EXTRA_REFERER = "referer"
        const val EXTRA_USER_AGENT = "user_agent"
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_TITLE_ID = "title_id"
        const val EXTRA_SLUG = "slug"
        const val EXTRA_TITLE_NAME = "title_name"
        const val EXTRA_MEDIA_TYPE = "media_type"
        const val EXTRA_EPISODE_ID = "episode_id"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"
        const val EXTRA_EPISODE_NAME = "episode_name"
        const val EXTRA_POSTER_URL = "poster_url"
        const val EXTRA_RESUME_SEC = "resume_sec"
        const val EXTRA_NEXT_EP_ID = "next_ep_id"
        const val EXTRA_NEXT_SEASON = "next_season"
        const val EXTRA_NEXT_EP_NUM = "next_ep_num"
        const val EXTRA_NEXT_EP_NAME = "next_ep_name"
        const val EXTRA_JAM_PENDING_PARTY = "jam_pending_party"
        const val EXTRA_JAM_PROPOSAL_ID = "jam_proposal_id"
    }

    private var onKeyWakeOsd: (() -> Unit)? = null
    private var onKeySeekDelta: ((Long) -> Unit)? = null
    private var onKeyTogglePlay: (() -> Unit)? = null
    private var isOsdVisibleHook: (() -> Boolean)? = null
    private var isTrackPickerOpenHook: (() -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val db = AppDatabase(this)
        val profileId = intent.getLongExtra(EXTRA_PROFILE_ID, 0L)
        val themeId = db.getProfile(profileId)?.theme ?: "default"

        val playlistUrl = intent.getStringExtra(EXTRA_PLAYLIST_URL).orEmpty()
        val referer = intent.getStringExtra(EXTRA_REFERER).orEmpty()
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()
        val domain = intent.getStringExtra(EXTRA_DOMAIN).orEmpty()

        val titleId = intent.getLongExtra(EXTRA_TITLE_ID, 0L)
        val slug = intent.getStringExtra(EXTRA_SLUG).orEmpty()
        val titleName = intent.getStringExtra(EXTRA_TITLE_NAME).orEmpty()
        val mediaType = intent.getStringExtra(EXTRA_MEDIA_TYPE).orEmpty()
        val episodeId = intent.getLongExtra(EXTRA_EPISODE_ID, 0L)
        val season = intent.getIntExtra(EXTRA_SEASON, 0)
        val episode = intent.getIntExtra(EXTRA_EPISODE, 0)
        val episodeName = intent.getStringExtra(EXTRA_EPISODE_NAME).orEmpty()
        val posterUrl = intent.getStringExtra(EXTRA_POSTER_URL).orEmpty()
        val resumeSec = intent.getLongExtra(EXTRA_RESUME_SEC, 0L)

        val nextEpId = intent.getLongExtra(EXTRA_NEXT_EP_ID, 0L)
        val nextSeason = intent.getIntExtra(EXTRA_NEXT_SEASON, 0)
        val nextEpNum = intent.getIntExtra(EXTRA_NEXT_EP_NUM, 0)
        val nextEpName = intent.getStringExtra(EXTRA_NEXT_EP_NAME).orEmpty()
        val jamPendingParty = intent.getBooleanExtra(EXTRA_JAM_PENDING_PARTY, false)
        val jamProposalId = intent.getStringExtra(EXTRA_JAM_PROPOSAL_ID).orEmpty()

        setContent {
            FilmViewerTheme(themeId = themeId) {
                NativePlayerScreen(
                    db = db,
                    domain = domain,
                    initialPlaylistUrl = playlistUrl,
                    initialReferer = referer,
                    userAgent = userAgent,
                    profileId = profileId,
                    titleId = titleId,
                    slug = slug,
                    titleName = titleName,
                    mediaType = mediaType,
                    initialEpId = episodeId,
                    initialSeason = season,
                    initialEpisode = episode,
                    initialEpName = episodeName,
                    posterUrl = posterUrl,
                    initialResumeSec = resumeSec,
                    initialNextEpId = nextEpId,
                    initialNextSeason = nextSeason,
                    initialNextEpNum = nextEpNum,
                    initialNextEpName = nextEpName,
                    initialJamPendingParty = jamPendingParty,
                    initialJamProposalId = jamProposalId,
                    registerKeyHooks = { wake, seekDelta, togglePlay, osdCheck, pickerCheck ->
                        onKeyWakeOsd = wake
                        onKeySeekDelta = seekDelta
                        onKeyTogglePlay = togglePlay
                        isOsdVisibleHook = osdCheck
                        isTrackPickerOpenHook = pickerCheck
                    },
                    onExit = { finish() }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val osdOpen = isOsdVisibleHook?.invoke() ?: true
            val pickerOpen = isTrackPickerOpenHook?.invoke() ?: false
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    onKeyTogglePlay?.invoke()
                    onKeyWakeOsd?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    val step = when {
                        event.repeatCount >= 8 -> -60_000L
                        event.repeatCount >= 4 -> -30_000L
                        event.repeatCount >= 1 -> -20_000L
                        else -> -10_000L
                    }
                    onKeySeekDelta?.invoke(step)
                    onKeyWakeOsd?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    val step = when {
                        event.repeatCount >= 8 -> 60_000L
                        event.repeatCount >= 4 -> 30_000L
                        event.repeatCount >= 1 -> 20_000L
                        else -> 10_000L
                    }
                    onKeySeekDelta?.invoke(step)
                    onKeyWakeOsd?.invoke()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!osdOpen && !pickerOpen) {
                        val step = when {
                            event.repeatCount >= 8 -> -60_000L
                            event.repeatCount >= 4 -> -30_000L
                            event.repeatCount >= 1 -> -20_000L
                            else -> -10_000L
                        }
                        onKeySeekDelta?.invoke(step)
                        onKeyWakeOsd?.invoke()
                        return true
                    }
                    onKeyWakeOsd?.invoke()
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!osdOpen && !pickerOpen) {
                        val step = when {
                            event.repeatCount >= 8 -> 60_000L
                            event.repeatCount >= 4 -> 30_000L
                            event.repeatCount >= 1 -> 20_000L
                            else -> 10_000L
                        }
                        onKeySeekDelta?.invoke(step)
                        onKeyWakeOsd?.invoke()
                        return true
                    }
                    onKeyWakeOsd?.invoke()
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!osdOpen && !pickerOpen) {
                        onKeyWakeOsd?.invoke()
                        return true
                    }
                    onKeyWakeOsd?.invoke()
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    onKeyWakeOsd?.invoke()
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
private fun NativePlayerScreen(
    db: AppDatabase,
    domain: String,
    initialPlaylistUrl: String,
    initialReferer: String,
    userAgent: String,
    profileId: Long,
    titleId: Long,
    slug: String,
    titleName: String,
    mediaType: String,
    initialEpId: Long,
    initialSeason: Int,
    initialEpisode: Int,
    initialEpName: String,
    posterUrl: String,
    initialResumeSec: Long,
    initialNextEpId: Long,
    initialNextSeason: Int,
    initialNextEpNum: Int,
    initialNextEpName: String,
    initialJamPendingParty: Boolean,
    initialJamProposalId: String,
    registerKeyHooks: (
        wake: () -> Unit,
        seekDelta: (Long) -> Unit,
        togglePlay: () -> Unit,
        isOsdVisible: () -> Boolean,
        isTrackPickerOpen: () -> Boolean
    ) -> Unit,
    onExit: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val client = remember { StreamingClient(context.applicationContext) }
    val jam by JamManager.state.collectAsState()
    val isCompactPlayer = !metrics.isTv && metrics.screenWidthDp < 780

    var currentPlaylistUrl by remember { mutableStateOf(initialPlaylistUrl) }
    var currentReferer by remember { mutableStateOf(initialReferer) }
    var curEpId by remember { mutableLongStateOf(initialEpId) }
    var curSeason by remember { mutableIntStateOf(initialSeason) }
    var curEpisode by remember { mutableIntStateOf(initialEpisode) }
    var curEpName by remember { mutableStateOf(initialEpName) }

    var nextEpId by remember { mutableLongStateOf(initialNextEpId) }
    var nextSeason by remember { mutableIntStateOf(initialNextSeason) }
    var nextEpNum by remember { mutableIntStateOf(initialNextEpNum) }
    var nextEpName by remember { mutableStateOf(initialNextEpName) }

    var isPlaying by remember { mutableStateOf(!initialJamPendingParty) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(initialResumeSec * 1000L) }
    var zoomCrop by remember { mutableStateOf(false) }
    var pendingPartyMode by remember { mutableStateOf(initialJamPendingParty) }
    var pendingPartyReadySent by remember { mutableStateOf(false) }
    var showJamQuickMenu by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(initialResumeSec * 1000L) }
    var scrubSeq by remember { mutableIntStateOf(0) }
    var lastScrubPressAtMs by remember { mutableLongStateOf(0L) }
    var scrubStreak by remember { mutableIntStateOf(0) }

    var osdVisible by remember { mutableStateOf(true) }
    var osdTouchCounter by remember { mutableIntStateOf(0) }
    var trackPickerMode by remember { mutableStateOf<String?>(null) } // "audio" | "subs" | "quality"
    var tracksSnapshot by remember { mutableStateOf(Tracks.EMPTY) }
    var jamNotice by remember { mutableStateOf<String?>(null) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var suppressJamOut by remember { mutableStateOf(false) }
    var containerWidthPx by remember { mutableIntStateOf(0) }

    val syncPlaying = remember { AtomicBoolean(true) }
    val syncPosBits = remember { AtomicLong(java.lang.Double.doubleToRawLongBits(initialResumeSec.toDouble())) }
    val playButtonFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    val backButtonFocus = remember { FocusRequester() }

    val exoPlayer = remember {
        val playerOkHttp = SharedNetwork.baseClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val orig = chain.request()
                val reqBuilder = orig.newBuilder()
                if (userAgent.isNotBlank()) reqBuilder.header("User-Agent", userAgent)
                val refToUse = currentReferer.ifBlank { if (domain.isNotBlank()) "https://$domain/" else "" }
                if (refToUse.isNotBlank()) reqBuilder.header("Referer", refToUse)
                val cfCookie = CloudflareCookieHelper.getCookieHeader(orig.url.toString())
                if (cfCookie.isNotBlank() && orig.header("Cookie").isNullOrBlank()) {
                    reqBuilder.header("Cookie", cfCookie)
                }
                val resp = chain.proceed(reqBuilder.build())
                // Automatic VixCloud 403 ?b=1 retry on playlists
                val path = orig.url.encodedPath
                if (resp.code == 403 &&
                    (path.contains("playlist") || path.endsWith(".m3u8")) &&
                    orig.url.queryParameter("b") == null
                ) {
                    resp.close()
                    val retryUrl = orig.url.newBuilder().addQueryParameter("b", "1").build()
                    val retryReq = reqBuilder.url(retryUrl).build()
                    chain.proceed(retryReq)
                } else {
                    resp
                }
            }
            .build()

        val bandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(4_500_000L)
            .build()
        val trackSelectionFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 1_500,
            /* maxDurationForQualityDecreaseMs = */ 12_000,
            /* minDurationToRetainAfterDiscardMs = */ 8_000,
            /* bandwidthFraction = */ 0.85f
        )
        val trackSelector = DefaultTrackSelector(context, trackSelectionFactory).apply {
            parameters = buildUponParameters()
                .clearVideoSizeConstraints()
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowVideoNonSeamlessAdaptiveness(true)
                .setForceHighestSupportedBitrate(false)
                .build()
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 45_000,
                /* bufferForPlaybackMs = */ 800,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val dsFactory = OkHttpDataSource.Factory(playerOkHttp)
        val hlsFactory = HlsMediaSource.Factory(dsFactory)
            .setAllowChunklessPreparation(true)
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(hlsFactory)
            .build()
    }

    fun loadSource(url: String, startSec: Long) {
        playerError = null
        isBuffering = true
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        val startMs = if (startSec > 2L) startSec * 1000L else 0L
        exoPlayer.setMediaItem(item, startMs)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = !pendingPartyMode
    }

    fun saveProgressNow() {
        val posSec = exoPlayer.currentPosition / 1000L
        val durSec = exoPlayer.duration.coerceAtLeast(0L) / 1000L
        if (profileId > 0 && titleId > 0 && posSec >= 5L) {
            db.upsertProgress(
                ContinueItem(
                    profileId = profileId,
                    titleId = titleId,
                    slug = slug,
                    titleName = titleName,
                    mediaType = mediaType,
                    episodeId = curEpId,
                    season = curSeason,
                    episode = curEpisode,
                    episodeName = curEpName,
                    posterUrl = posterUrl,
                    positionSec = posSec,
                    durationSec = durSec
                )
            )
        }
    }

    fun startNextEpisode() {
        if (nextEpId <= 0L) return
        saveProgressNow()
        scope.launch {
            runCatching {
                client.resolveStream(
                    domain = domain,
                    titleId = titleId,
                    slug = slug,
                    titleName = titleName,
                    mediaType = "tv",
                    episodeId = nextEpId,
                    season = nextSeason,
                    episode = nextEpNum,
                    episodeName = nextEpName,
                    posterUrl = posterUrl
                )
            }.onSuccess { stream ->
                currentReferer = stream.referer
                currentPlaylistUrl = stream.playlistUrl
                curEpId = stream.episodeId
                curSeason = stream.season
                curEpisode = stream.episode
                curEpName = stream.episodeName
                nextEpId = stream.nextEpisodeId ?: 0L
                nextSeason = stream.nextSeason ?: 0
                nextEpNum = stream.nextEpisodeNumber ?: 0
                nextEpName = stream.nextEpisodeName.orEmpty()
                JamManager.announceMedia(
                    JamRemoteMedia(
                        id = titleId,
                        slug = slug,
                        title = titleName,
                        mediaType = "tv",
                        season = curSeason,
                        episode = curEpisode
                    )
                )
                loadSource(stream.playlistUrl, 0L)
            }.onFailure { err ->
                playerError = "Impossibile caricare prossimo episodio: ${err.message}"
            }
        }
    }

    LaunchedEffect(Unit) {
        loadSource(currentPlaylistUrl, initialResumeSec)
    }

    // Resolve next episode asynchronously after playback begins so episode startup never blocks
    LaunchedEffect(curEpId, curSeason, mediaType, domain) {
        if (mediaType == "tv" && curEpId > 0L && curSeason > 0 && nextEpId <= 0L && domain.isNotBlank()) {
            val next = client.resolveNextEpisode(domain, titleId, slug, curSeason, curEpId)
            if (next != null) {
                nextEpId = next.id
                nextSeason = next.season
                nextEpNum = next.number
                nextEpName = next.name
            }
        }
    }

    LaunchedEffect(Unit) {
        registerKeyHooks(
            {
                osdVisible = true
                osdTouchCounter++
            },
            { delta ->
                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                val target = (exoPlayer.currentPosition + delta).coerceIn(0L, maxDur)
                exoPlayer.seekTo(target)
                positionMs = target
                val sec = delta / 1000L
                seekFeedback = if (sec < 0) "${sec}s" else "+${sec}s"
                if (!suppressJamOut) JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
            },
            {
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                    if (!suppressJamOut) JamManager.sendPlayback("PAUSE", exoPlayer.currentPosition / 1000.0, false)
                } else {
                    exoPlayer.play()
                    if (!suppressJamOut) JamManager.sendPlayback("PLAY", exoPlayer.currentPosition / 1000.0, true)
                }
            },
            { osdVisible },
            { trackPickerMode != null || showJamQuickMenu || jam.activeParty != null || jam.countdownValue != null }
        )
    }

    fun exitPlayerCleanly() {
        saveProgressNow()
        JamManager.onPlayerClosed()
        onExit()
    }

    // Listen to ExoPlayer events & JAM commands
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    if (pendingPartyMode && !pendingPartyReadySent) {
                        pendingPartyReadySent = true
                        JamManager.notifyPlayerReady(initialJamProposalId.ifBlank { null })
                    }
                }
                if (playbackState == Player.STATE_ENDED && nextEpId > 0L) {
                    startNextEpisode()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksSnapshot = tracks
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                isBuffering = false
                if (pendingPartyMode) {
                    pendingPartyMode = false
                    JamManager.onPlayerClosed()
                }
                playerError = error.localizedMessage ?: "Errore riproduzione stream"
            }
        }
        exoPlayer.addListener(listener)
        JamManager.attachPlayerProvider {
            syncPlaying.get() to java.lang.Double.longBitsToDouble(syncPosBits.get())
        }
        onDispose {
            saveProgressNow()
            JamManager.onPlayerClosed()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                saveProgressNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Poll position & save progress periodically
    LaunchedEffect(Unit) {
        var loops = 0
        while (true) {
            val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            positionMs = curPos
            syncPlaying.set(exoPlayer.isPlaying)
            syncPosBits.set(java.lang.Double.doubleToRawLongBits(curPos / 1000.0))
            if (exoPlayer.duration > 0L) durationMs = exoPlayer.duration
            loops++
            if (loops % 10 == 0) saveProgressNow()
            delay(500L)
        }
    }

    // Collect JAM incoming sync commands
    LaunchedEffect(Unit) {
        JamManager.commands.collect { cmd ->
            when (cmd) {
                is JamCommand.RemotePlayPause -> {
                    suppressJamOut = true
                    exoPlayer.seekTo((cmd.timeSec * 1000.0).toLong())
                    if (cmd.playing) exoPlayer.play() else exoPlayer.pause()
                    jamNotice = "${cmd.fromNick}: ${if (cmd.playing) "▶ Play" else "⏸ Pausa"}"
                    delay(200L)
                    suppressJamOut = false
                }
                is JamCommand.RemoteSeek -> {
                    suppressJamOut = true
                    exoPlayer.seekTo((cmd.timeSec * 1000.0).toLong())
                    cmd.playing?.let { shouldPlay ->
                        if (shouldPlay) exoPlayer.play() else exoPlayer.pause()
                    }
                    jamNotice = "${cmd.fromNick}: Sincronizzato a ${formatTimeMs((cmd.timeSec * 1000.0).toLong())}"
                    delay(200L)
                    suppressJamOut = false
                }
                is JamCommand.PartyStartPlayback -> {
                    pendingPartyMode = false
                    suppressJamOut = true
                    if (cmd.targetTimeSec > 2.0) {
                        exoPlayer.seekTo((cmd.targetTimeSec * 1000.0).toLong())
                    }
                    exoPlayer.play()
                    jamNotice = "Watch Party avviato!"
                    delay(250L)
                    suppressJamOut = false
                }
                is JamCommand.PartyCancelled -> {
                    pendingPartyMode = false
                    exoPlayer.pause()
                    jamNotice = cmd.reason
                }
                is JamCommand.Toast -> jamNotice = cmd.message
            }
        }
    }

    LaunchedEffect(jamNotice) {
        if (!jamNotice.isNullOrBlank()) {
            delay(3_000L)
            jamNotice = null
        }
    }

    LaunchedEffect(seekFeedback) {
        if (!seekFeedback.isNullOrBlank()) {
            delay(900L)
            seekFeedback = null
        }
    }

    // Commit remote progress bar scrub after brief pause (so holding Left/Right glides smoothly)
    LaunchedEffect(isScrubbing, scrubSeq) {
        if (isScrubbing) {
            delay(320L)
            val target = scrubTargetMs
            exoPlayer.seekTo(target)
            positionMs = target
            isScrubbing = false
            if (!suppressJamOut) JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
        }
    }

    // Auto-hide OSD after 5s of inactivity during playback
    LaunchedEffect(osdVisible, osdTouchCounter, isPlaying, trackPickerMode, showJamQuickMenu, isScrubbing) {
        if (osdVisible && isPlaying && trackPickerMode == null && !showJamQuickMenu && !isScrubbing) {
            delay(5_000L)
            osdVisible = false
        }
    }

    BackHandler {
        when {
            showJamQuickMenu -> showJamQuickMenu = false
            trackPickerMode != null -> trackPickerMode = null
            jam.activeParty != null || jam.countdownValue != null -> exitPlayerCleanly()
            osdVisible -> osdVisible = false
            else -> exitPlayerCleanly()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerWidthPx = it.width }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    player = exoPlayer
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                view.resizeMode = if (zoomCrop) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer above AndroidView so PlayerView never swallows taps or double-taps
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            osdVisible = !osdVisible
                            osdTouchCounter++
                        },
                        onDoubleTap = { offset ->
                            val isLeft = containerWidthPx > 0 && offset.x < containerWidthPx / 2f
                            val delta = if (isLeft) -10_000L else 10_000L
                            val target = max(0L, exoPlayer.currentPosition + delta)
                            exoPlayer.seekTo(target)
                            positionMs = target
                            seekFeedback = if (isLeft) "↺ -10s" else "+10s ↻"
                            osdTouchCounter++
                            if (!suppressJamOut) JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
                        }
                    )
                }
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = pal.accent,
                modifier = Modifier.align(Alignment.Center).size(52.dp)
            )
        }

        if (!playerError.isNullOrBlank()) {
            Surface(
                color = pal.bgSurface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, pal.danger),
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text("Errore riproduzione stream", color = pal.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(playerError!!, color = pal.text2, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilmActionButton(label = "Riprova", onClick = { loadSource(currentPlaylistUrl, positionMs / 1000L) })
                        FilmActionButton(label = "Esci", primary = false, onClick = { exitPlayerCleanly() })
                    }
                }
            }
        }

        // Next Episode Floating Card (last 25 seconds of TV episode)
        val remainingSec = if (durationMs > 0L) (durationMs - positionMs) / 1000L else Long.MAX_VALUE
        if (nextEpId > 0L && remainingSec in 1L..25L) {
            Surface(
                color = pal.bgSurface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(if (metrics.isTv) 10.dp else 14.dp),
                border = BorderStroke(if (metrics.isTv) 1.5.dp else 2.dp, pal.accent),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (metrics.isTv) 18.dp else 24.dp, bottom = if (osdVisible) (if (metrics.isTv) 96.dp else 136.dp) else 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 9.dp else 12.dp),
                    modifier = Modifier.padding(if (metrics.isTv) 10.dp else 14.dp)
                ) {
                    Column {
                        Text("Prossimo episodio tra ${remainingSec}s", color = pal.accentHover, fontSize = if (metrics.isTv) 9.sp else 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "S%02dE%02d · %s".format(nextSeason, nextEpNum, nextEpName),
                            color = pal.text,
                            fontSize = if (metrics.isTv) 10.5.sp else 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilmActionButton(
                        label = "Avvia ora",
                        icon = Icons.Default.SkipNext,
                        onClick = { startNextEpisode() }
                    )
                }
            }
        }

        // JAM notification pill
        AnimatedVisibility(
            visible = !jamNotice.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
        ) {
            Surface(color = pal.accent, shape = RoundedCornerShape(50)) {
                Text(
                    text = "JAM · ${jamNotice.orEmpty()}",
                    color = Color.White,
                    fontSize = if (metrics.isTv) 10.sp else 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Seek feedback pill (double-tap / D-pad seek)
        AnimatedVisibility(
            visible = !seekFeedback.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(color = Color.Black.copy(alpha = 0.78f), shape = RoundedCornerShape(50), border = BorderStroke(1.dp, pal.accent)) {
                Text(
                    text = seekFeedback.orEmpty(),
                    color = Color.White,
                    fontSize = if (metrics.isTv) 13.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = if (metrics.isTv) 16.dp else 20.dp, vertical = if (metrics.isTv) 7.dp else 10.dp)
                )
            }
        }

        // Full OSD overlay
        AnimatedVisibility(
            visible = osdVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            LaunchedEffect(metrics.isTv) {
                if (metrics.isTv) runCatching { playButtonFocus.requestFocus() }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.85f),
                            0.32f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.92f)
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = if (metrics.isTv) 20.dp else 16.dp, vertical = if (metrics.isTv) 14.dp else 12.dp)
            ) {
                // Top bar
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 9.dp else 12.dp),
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    ) {
                        FilmActionButton(
                            label = if (isCompactPlayer) "" else "Indietro",
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            primary = false,
                            compact = isCompactPlayer,
                            modifier = Modifier
                                .focusRequester(backButtonFocus)
                                .focusProperties { down = seekBarFocus },
                            onClick = { exitPlayerCleanly() }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                titleName,
                                color = Color.White,
                                fontSize = if (metrics.isTv) 13.sp else if (isCompactPlayer) 15.sp else 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (mediaType == "tv" && curSeason > 0) {
                                Text(
                                    "S%02dE%02d · %s".format(curSeason, curEpisode, curEpName),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = if (metrics.isTv) 9.5.sp else 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (jam.connected) {
                        val jamBadgeInteraction = remember { MutableInteractionSource() }
                        val jamBadgeFocused by jamBadgeInteraction.collectIsFocusedAsState()
                        Surface(
                            color = if (jamBadgeFocused) pal.green.copy(alpha = 0.42f) else pal.green.copy(alpha = 0.25f),
                            border = BorderStroke(if (jamBadgeFocused) 2.dp else 1.dp, if (jamBadgeFocused) Color.White else pal.green),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clickable(interactionSource = jamBadgeInteraction, indication = null) {
                                osdTouchCounter++
                                showJamQuickMenu = true
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Default.Group, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (metrics.isTv) 12.dp else 14.dp))
                                Text(
                                    text = "JAM ${jam.formattedRoomCode} (${jam.peers.size + 1})",
                                    color = Color.White,
                                    fontSize = if (metrics.isTv) 9.sp else 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // Bottom seek + transport controls
                val seekBarInteraction = remember { MutableInteractionSource() }
                val seekBarFocused by seekBarInteraction.collectIsFocusedAsState()
                val displayedPosMs = if (isScrubbing) scrubTargetMs else positionMs
                val sliderValue = if (durationMs > 0L) (displayedPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

                Column(
                    verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 5.dp else 8.dp),
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                ) {
                    if (seekBarFocused || isScrubbing) {
                        val deltaSec = (displayedPosMs - positionMs) / 1000L
                        val deltaHint = if (isScrubbing && kotlin.math.abs(deltaSec) >= 2L) {
                            val sign = if (deltaSec > 0) "+" else "-"
                            val absSec = kotlin.math.abs(deltaSec)
                            val deltaStr = if (absSec >= 60L) "${absSec / 60L}m ${absSec % 60L}s" else "${absSec}s"
                            " · $sign$deltaStr"
                        } else {
                            " · Usa ◀ ▶ per scorrere velocemente"
                        }
                        Surface(
                            color = pal.bgSurface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, pal.accentHover),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = "${formatTimeMs(displayedPosMs)} / ${formatTimeMs(durationMs)}$deltaHint",
                                color = Color.White,
                                fontSize = if (metrics.isTv) 10.sp else 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 8.dp else 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (seekBarFocused) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                            .border(
                                width = if (seekBarFocused) 2.dp else 0.dp,
                                color = if (seekBarFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = if (seekBarFocused) 8.dp else 0.dp, vertical = 2.dp)
                            .focusRequester(seekBarFocus)
                            .focusProperties {
                                up = backButtonFocus
                                down = playButtonFocus
                            }
                            .onFocusChanged { fs ->
                                if (!fs.isFocused && isScrubbing) {
                                    val target = scrubTargetMs
                                    exoPlayer.seekTo(target)
                                    positionMs = target
                                    isScrubbing = false
                                    if (!suppressJamOut) JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
                                }
                            }
                            .onPreviewKeyEvent { keyEvent ->
                                val nativeEvent = keyEvent.nativeKeyEvent
                                if (nativeEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (nativeEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            val now = android.os.SystemClock.uptimeMillis()
                                            val consecutive = (now - lastScrubPressAtMs) < 420L || nativeEvent.repeatCount > 0
                                            scrubStreak = if (consecutive) (scrubStreak + 1).coerceAtMost(20) else 0
                                            lastScrubPressAtMs = now
                                            osdTouchCounter++
                                            val dur = durationMs.coerceAtLeast(0L)
                                            val baseStep = if (dur > 0L) (dur / 120L).coerceIn(10_000L, 45_000L) else 15_000L
                                            val multiplier = when {
                                                scrubStreak >= 10 -> 8L
                                                scrubStreak >= 6 -> 4L
                                                scrubStreak >= 3 -> 2L
                                                else -> 1L
                                            }
                                            val dir = if (nativeEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1L else -1L
                                            val basePos = if (isScrubbing) scrubTargetMs else positionMs
                                            val nextTarget = if (dur > 0L) {
                                                (basePos + dir * baseStep * multiplier).coerceIn(0L, dur)
                                            } else {
                                                max(0L, basePos + dir * baseStep * multiplier)
                                            }
                                            scrubTargetMs = nextTarget
                                            isScrubbing = true
                                            scrubSeq++
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        KeyEvent.KEYCODE_ENTER -> {
                                            osdTouchCounter++
                                            if (isScrubbing) {
                                                val target = scrubTargetMs
                                                exoPlayer.seekTo(target)
                                                positionMs = target
                                                isScrubbing = false
                                                if (!suppressJamOut) JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
                                            } else {
                                                if (exoPlayer.isPlaying) {
                                                    exoPlayer.pause()
                                                    if (!suppressJamOut) JamManager.sendPlayback("PAUSE", exoPlayer.currentPosition / 1000.0, false)
                                                } else {
                                                    exoPlayer.play()
                                                    if (!suppressJamOut) JamManager.sendPlayback("PLAY", exoPlayer.currentPosition / 1000.0, true)
                                                }
                                            }
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            }
                            .focusable(interactionSource = seekBarInteraction)
                    ) {
                        Text(
                            formatTimeMs(displayedPosMs),
                            color = if (seekBarFocused || isScrubbing) pal.accentHover else Color.White,
                            fontSize = if (metrics.isTv) 10.sp else 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            softWrap = false
                        )
                        Slider(
                            value = sliderValue,
                            onValueChange = { ratio ->
                                osdTouchCounter++
                                if (durationMs > 0L) {
                                    val target = (ratio * durationMs).toLong()
                                    exoPlayer.seekTo(target)
                                    positionMs = target
                                }
                            },
                            onValueChangeFinished = {
                                if (!suppressJamOut) JamManager.sendPlayback("SEEK", exoPlayer.currentPosition / 1000.0, exoPlayer.isPlaying)
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = if (seekBarFocused) Color.White else pal.accentHover,
                                activeTrackColor = if (seekBarFocused) pal.accentHover else pal.accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .focusProperties { canFocus = false }
                        )
                        Text(
                            formatTimeMs(durationMs),
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = if (metrics.isTv) 10.sp else 12.sp,
                            softWrap = false
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val upToSeekBar = Modifier.focusProperties { up = seekBarFocus }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilmActionButton(
                                label = "-10s",
                                icon = Icons.Default.Replay10,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = {
                                    osdTouchCounter++
                                    val target = max(0L, exoPlayer.currentPosition - 10_000L)
                                    exoPlayer.seekTo(target)
                                    JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
                                }
                            )
                            FilmActionButton(
                                label = if (isPlaying) "Pausa" else "Play",
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                compact = isCompactPlayer,
                                onClick = {
                                    osdTouchCounter++
                                    if (exoPlayer.isPlaying) {
                                        exoPlayer.pause()
                                        JamManager.sendPlayback("PAUSE", exoPlayer.currentPosition / 1000.0, false)
                                    } else {
                                        exoPlayer.play()
                                        JamManager.sendPlayback("PLAY", exoPlayer.currentPosition / 1000.0, true)
                                    }
                                },
                                modifier = Modifier
                                    .focusRequester(playButtonFocus)
                                    .then(upToSeekBar)
                            )
                            FilmActionButton(
                                label = "+10s",
                                icon = Icons.Default.Forward10,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = {
                                    osdTouchCounter++
                                    val target = exoPlayer.currentPosition + 10_000L
                                    exoPlayer.seekTo(target)
                                    JamManager.sendPlayback("SEEK", target / 1000.0, exoPlayer.isPlaying)
                                }
                            )
                            if (nextEpId > 0L) {
                                FilmActionButton(
                                    label = if (isCompactPlayer) "Succ." else "Prossimo",
                                    icon = Icons.Default.SkipNext,
                                    primary = false,
                                    compact = isCompactPlayer,
                                    modifier = upToSeekBar,
                                    onClick = { startNextEpisode() }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilmActionButton(
                                label = if (isCompactPlayer) "" else "Audio",
                                icon = Icons.Default.Audiotrack,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = { osdTouchCounter++; trackPickerMode = "audio" }
                            )
                            FilmActionButton(
                                label = if (isCompactPlayer) "" else "Sottotitoli",
                                icon = Icons.Default.ClosedCaption,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = { osdTouchCounter++; trackPickerMode = "subs" }
                            )
                            FilmActionButton(
                                label = if (isCompactPlayer) "" else "Qualità",
                                icon = Icons.Default.HighQuality,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = { osdTouchCounter++; trackPickerMode = "quality" }
                            )
                            FilmActionButton(
                                label = if (isCompactPlayer) "" else if (zoomCrop) "Adatta" else "Zoom",
                                icon = Icons.Default.AspectRatio,
                                primary = false,
                                compact = isCompactPlayer,
                                modifier = upToSeekBar,
                                onClick = { osdTouchCounter++; zoomCrop = !zoomCrop }
                            )
                        }
                    }
                }
            }
        }

        // Watch Party Waiting Overlay (blocks playback until ready & 3-2-1-VIA!)
        val activeParty = jam.activeParty
        if (activeParty != null && jam.countdownValue == null && playerError.isNullOrBlank()) {
            WatchPartyWaitingOverlay(
                party = activeParty,
                jam = jam,
                titleName = titleName,
                isTv = metrics.isTv,
                isBuffering = isBuffering,
                onStartNow = { JamManager.startNow() },
                onWatchSolo = {
                    pendingPartyMode = false
                    JamManager.cancelParty(notifyRemote = true)
                    exoPlayer.play()
                },
                onCancelAndExit = { exitPlayerCleanly() }
            )
        }

        // Synchronized 3 - 2 - 1 - VIA! countdown overlay
        jam.countdownValue?.let { countVal ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = countVal,
                        color = if (countVal == "VIA!") pal.green else pal.accentHover,
                        fontSize = if (metrics.isTv) 62.sp else 84.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = "Watch Party sincronizzato • ${jam.formattedRoomCode}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = if (metrics.isTv) 12.sp else 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // In-player JAM Quick Menu (Force Sync / Leave Room)
        if (showJamQuickMenu) {
            PlayerJamQuickDialog(
                jam = jam,
                isTv = metrics.isTv,
                onForceSync = {
                    JamManager.forceSync()
                    showJamQuickMenu = false
                },
                onLeaveJam = {
                    JamManager.leaveRoom(notify = true)
                    pendingPartyMode = false
                    showJamQuickMenu = false
                },
                onDismiss = { showJamQuickMenu = false }
            )
        }

        // Track Picker Dialog (Audio / Subtitles / Quality)
        if (trackPickerMode != null) {
            val mode = trackPickerMode!!
            val trackType = when (mode) {
                "audio" -> C.TRACK_TYPE_AUDIO
                "subs" -> C.TRACK_TYPE_TEXT
                else -> C.TRACK_TYPE_VIDEO
            }
            val options = extractTrackOptions(tracksSnapshot, trackType, mode)
            AlertDialog(
                onDismissRequest = { trackPickerMode = null },
                containerColor = pal.bgSurface,
                titleContentColor = pal.text,
                title = {
                    Text(
                        text = when (mode) {
                            "audio" -> "Seleziona Traccia Audio"
                            "subs" -> "Seleziona Sottotitoli"
                            else -> "Seleziona Qualità Video"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        if (mode == "subs") {
                            TrackOptionRow("Disattivati", selected = options.none { it.selected }) {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                trackPickerMode = null
                            }
                        }
                        if (mode == "quality") {
                            val hasExplicitVideoOverride = exoPlayer.trackSelectionParameters.overrides.keys.any {
                                it.type == C.TRACK_TYPE_VIDEO
                            }
                            TrackOptionRow("Automatica (Massima qualità rete)", selected = !hasExplicitVideoOverride) {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                    .build()
                                trackPickerMode = null
                            }
                        }
                        if (options.isEmpty() && mode != "quality") {
                            Text("Nessuna traccia aggiuntiva disponibile in questo flusso.", color = pal.text2, fontSize = 13.sp)
                        } else {
                            options.forEach { opt ->
                                TrackOptionRow(opt.label, selected = opt.selected) {
                                    val group = tracksSnapshot.groups[opt.groupIndex].mediaTrackGroup
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(trackType, false)
                                        .setOverrideForType(TrackSelectionOverride(group, opt.trackIndex))
                                        .build()
                                    trackPickerMode = null
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { trackPickerMode = null }) {
                        Text("Chiudi", color = pal.text2)
                    }
                }
            )
        }
    }
}

@Composable
private fun TrackOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalFilmPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
    Surface(
        color = if (selected) pal.accentMuted else if (focused) pal.bgHover else pal.bgRaised,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) focusRingColor else if (selected) pal.accent else pal.border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Text(
            text = if (selected) "✓  $label" else label,
            color = pal.text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@OptIn(UnstableApi::class)
private fun extractTrackOptions(tracks: Tracks, trackType: Int, mode: String): List<TrackOption> {
    val list = mutableListOf<TrackOption>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type != trackType) return@forEachIndexed
        for (tIdx in 0 until group.length) {
            if (!group.isTrackSupported(tIdx)) continue
            val fmt = group.getTrackFormat(tIdx)
            val label = when (mode) {
                "quality" -> {
                    val h = fmt.height
                    val br = if (fmt.bitrate > 0) " (${fmt.bitrate / 1000} kbps)" else ""
                    if (h > 0) "${h}p$br" else fmt.label ?: "Stream #${tIdx + 1}"
                }
                else -> {
                    val lang = fmt.language.orEmpty()
                    val name = fmt.label.orEmpty()
                    listOf(name, lang.uppercase()).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        .ifBlank { "Traccia #${list.size + 1}" }
                }
            }
            list += TrackOption(
                id = "${gIdx}_$tIdx",
                label = label,
                groupIndex = gIdx,
                trackIndex = tIdx,
                selected = group.isTrackSelected(tIdx)
            )
        }
    }
    return if (mode == "quality") list.sortedByDescending { it.label.substringBefore('p').toIntOrNull() ?: 0 } else list
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
private fun WatchPartyWaitingOverlay(
    party: JamActiveParty,
    jam: JamUiState,
    titleName: String,
    isTv: Boolean,
    isBuffering: Boolean,
    onStartNow: () -> Unit,
    onWatchSolo: () -> Unit,
    onCancelAndExit: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val focusStart = remember { FocusRequester() }
    val focusCancel = remember { FocusRequester() }
    LaunchedEffect(party.proposalId, party.isInitiator) {
        runCatching {
            if (party.isInitiator) focusStart.requestFocus() else focusCancel.requestFocus()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(if (isTv) 20.dp else 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(if (isTv) 16.dp else 20.dp),
            border = BorderStroke(1.5.dp, pal.accent.copy(alpha = 0.7f)),
            shadowElevation = 24.dp,
            modifier = Modifier.widthIn(max = if (isTv) 480.dp else 460.dp).fillMaxWidth()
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
                        color = pal.accent.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, pal.accent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.Group, contentDescription = null, tint = pal.accentHover, modifier = Modifier.size(13.dp))
                            Text(
                                text = "WATCH PARTY ${jam.formattedRoomCode}",
                                color = pal.accentHover,
                                fontSize = if (isTv) 9.sp else 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (!party.localReady || isBuffering) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CircularProgressIndicator(color = pal.accent, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text("Preparazione video...", color = pal.text2, fontSize = if (isTv) 9.5.sp else 11.sp)
                        }
                    } else {
                        Text("Video pronto!", color = pal.green, fontSize = if (isTv) 9.5.sp else 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    text = titleName,
                    color = pal.text,
                    fontSize = if (isTv) 15.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = party.statusDetail.ifBlank {
                        if (party.isInitiator) "In attesa delle risposte dei partecipanti..."
                        else "In attesa che ${party.initiatorNick} avvii la visione..."
                    },
                    color = pal.text2,
                    fontSize = if (isTv) 10.5.sp else 13.sp
                )

                if (party.isInitiator && party.participants.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(pal.bgRaised)
                            .padding(if (isTv) 9.dp else 12.dp)
                    ) {
                        party.participants.entries.forEach { (peerId, st) ->
                            val nick = jam.peers[peerId]?.nickname ?: "Partecipante"
                            val (statusText, statusColor) = when (st) {
                                JamParticipantStatus.PENDING -> "In attesa..." to pal.text2
                                JamParticipantStatus.ACCEPTED,
                                JamParticipantStatus.LOADING -> "Caricamento video..." to pal.accentHover
                                JamParticipantStatus.READY -> "Pronto al via!" to pal.green
                                JamParticipantStatus.DECLINED -> "Ha rifiutato" to pal.danger
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = nick,
                                    color = pal.text,
                                    fontSize = if (isTv) 10.5.sp else 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Surface(
                                    color = statusColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = statusText,
                                        color = statusColor,
                                        fontSize = if (isTv) 9.sp else 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (party.isInitiator) {
                        FilmActionButton(
                            label = "Avvia ora per tutti",
                            icon = Icons.Default.PlayArrow,
                            primary = true,
                            onClick = onStartNow,
                            modifier = Modifier.fillMaxWidth().focusRequester(focusStart)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilmActionButton(
                            label = "Guarda da solo",
                            primary = false,
                            onClick = onWatchSolo,
                            modifier = Modifier.weight(1f)
                        )
                        FilmActionButton(
                            label = if (party.isInitiator) "Annulla ed esci" else "Esci dal Party",
                            icon = Icons.Default.Close,
                            primary = false,
                            onClick = onCancelAndExit,
                            modifier = Modifier.weight(1f).let { if (!party.isInitiator) it.focusRequester(focusCancel) else it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerJamQuickDialog(
    jam: JamUiState,
    isTv: Boolean,
    onForceSync: () -> Unit,
    onLeaveJam: () -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val focusSync = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusSync.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.5.dp, pal.green.copy(alpha = 0.65f)),
            modifier = Modifier
                .widthIn(max = if (isTv) 420.dp else 430.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier.padding(if (isTv) 16.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 9.dp else 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "JAM ${jam.formattedRoomCode}",
                        color = pal.text,
                        fontSize = if (isTv) 14.sp else 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(color = pal.green.copy(alpha = 0.2f), shape = RoundedCornerShape(50)) {
                        Text(
                            text = "${jam.peers.size + 1} connessi",
                            color = pal.green,
                            fontSize = if (isTv) 9.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (jam.peers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        jam.peers.values.forEach { peer ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(pal.bgRaised)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (peer.isHost) "${peer.nickname} (Host)" else peer.nickname,
                                    color = pal.text,
                                    fontSize = if (isTv) 10.sp else 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = buildString {
                                        append(if (peer.isPlaying) "▶ " else "⏸ ")
                                        append(formatTimeMs((peer.currentTimeSec * 1000.0).toLong()))
                                        peer.latencyMs?.let { append(" · ${it}ms") }
                                    },
                                    color = pal.text2,
                                    fontSize = if (isTv) 9.5.sp else 11.5.sp
                                )
                            }
                        }
                    }
                } else {
                    Text("Sei l'unico partecipante in questa stanza al momento.", color = pal.text2, fontSize = if (isTv) 10.sp else 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    FilmActionButton(
                        label = "Forza Sincronizzazione",
                        icon = Icons.Default.Sync,
                        primary = true,
                        onClick = onForceSync,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusSync)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilmActionButton(
                            label = "Esci dalla JAM",
                            icon = Icons.Default.Close,
                            primary = false,
                            onClick = onLeaveJam,
                            modifier = Modifier.weight(1f)
                        )
                        FilmActionButton(
                            label = "Chiudi",
                            primary = false,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
