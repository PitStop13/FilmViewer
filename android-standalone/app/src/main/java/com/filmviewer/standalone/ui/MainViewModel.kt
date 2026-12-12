package com.filmviewer.standalone.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.filmviewer.standalone.data.db.AppDatabase
import com.filmviewer.standalone.data.jam.JamCommand
import com.filmviewer.standalone.data.jam.JamManager
import com.filmviewer.standalone.data.jam.JamProposalMedia
import com.filmviewer.standalone.data.jam.JamRemoteMedia
import com.filmviewer.standalone.data.model.AppNotification
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.model.EpisodeInfo
import com.filmviewer.standalone.data.model.HomeData
import com.filmviewer.standalone.data.model.Profile
import com.filmviewer.standalone.data.model.SeriesWatch
import com.filmviewer.standalone.data.model.TitleDetail
import com.filmviewer.standalone.data.model.TitleSummary
import com.filmviewer.standalone.data.network.DohDns
import com.filmviewer.standalone.data.network.DomainRecoveryService
import com.filmviewer.standalone.data.network.FilmImageLoader
import com.filmviewer.standalone.data.network.StreamingClient
import com.filmviewer.standalone.ui.player.PlayerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AppSection {
    HOME,
    SEARCH,
    FAVORITES,
    JAM,
    NOTIFICATIONS,
    SETTINGS
}

data class MainUiState(
    val profiles: List<Profile> = emptyList(),
    val activeProfile: Profile? = null,
    val activeSection: AppSection = AppSection.HOME,
    val domain: String = "",
    val autoRecoveryEnabled: Boolean = true,
    val domainStatusMessage: String = "",
    val isDiscoveringDomain: Boolean = false,
    val mediaTypeFilter: String = "all", // "all" | "movie" | "tv"
    val isHomeLoading: Boolean = false,
    val homeError: String? = null,
    val homeData: HomeData? = null,
    val continueWatching: List<ContinueItem> = emptyList(),
    val favorites: List<TitleSummary> = emptyList(),
    val followedSeries: List<SeriesWatch> = emptyList(),
    val notifications: List<AppNotification> = emptyList(),
    val unreadNotifications: Int = 0,
    // Search
    val searchQuery: String = "",
    val searchTypeFilter: String = "all",
    val searchResults: List<TitleSummary> = emptyList(),
    val searchPage: Int = 1,
    val searchLastPage: Int = 1,
    val isSearching: Boolean = false,
    val searchError: String? = null,
    // Title Detail Sheet / Screen
    val selectedTitle: TitleDetail? = null,
    val selectedSeasonNumber: Int = 1,
    val selectedEpisodes: List<EpisodeInfo> = emptyList(),
    val isDetailLoading: Boolean = false,
    val isEpisodesLoading: Boolean = false,
    val detailError: String? = null,
    val isPreparingStream: Boolean = false,
    val pendingJamPlayRequest: PendingJamPlayRequest? = null,
    val toastMessage: String? = null
)

data class PendingJamPlayRequest(
    val titleId: Long,
    val slug: String,
    val titleName: String,
    val mediaType: String,
    val posterUrl: String,
    val episodeId: Long = 0L,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeName: String = "",
    val overrideResumeSec: Long? = null,
    val peersCount: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val db = AppDatabase(application)
    val client = StreamingClient(application)

    private val _ui = MutableStateFlow(MainUiState())
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    private var homeJob: Job? = null
    private var detailJob: Job? = null
    private var streamJob: Job? = null

    fun cancelPendingLoadings() {
        detailJob?.cancel()
        streamJob?.cancel()
        _ui.value = _ui.value.copy(
            isDetailLoading = false,
            isPreparingStream = false
        )
    }

    init {
        loadInitialState()
        viewModelScope.launch {
            JamManager.commands.collect { cmd ->
                when (cmd) {
                    is JamCommand.Toast -> showToast(cmd.message)
                    is JamCommand.PartyCancelled -> showToast(cmd.reason)
                    else -> Unit
                }
            }
        }
    }

    private fun loadInitialState() {
        val profiles = db.listProfiles()
        val domain = db.getSetting("domain", "")
        val autoRec = db.getSetting("domain_auto_recovery", "true") != "false"
        FilmImageLoader.currentDomain = domain
        JamManager.setActiveDomain(domain)

        _ui.value = _ui.value.copy(
            profiles = profiles,
            domain = domain,
            autoRecoveryEnabled = autoRec
        )
    }

    fun clearToast() {
        _ui.value = _ui.value.copy(toastMessage = null)
    }

    fun showToast(msg: String) {
        _ui.value = _ui.value.copy(toastMessage = msg)
    }

    // ── Profiles ────────────────────────────────────────────────────────────────

    fun createProfile(name: String, avatarColor: String?, parentalControl: Boolean, onDone: (Boolean, String?) -> Unit) {
        val res = db.createProfile(name, avatarColor, parentalControl)
        res.onSuccess { created ->
            val updated = db.listProfiles()
            _ui.value = _ui.value.copy(profiles = updated)
            // Automatically enter first profile on initial launch
            if (updated.size == 1) {
                selectProfile(created)
            }
            onDone(true, if (created.isAdmin) "Profilo Admin '${created.name}' creato" else "Profilo '${created.name}' creato")
        }.onFailure { err ->
            onDone(false, err.message ?: "Errore creazione profilo")
        }
    }

    fun selectProfile(profile: Profile) {
        db.setSetting("last_profile_id", profile.id.toString())
        JamManager.setNickname(profile.name)
        refreshProfileScopedData(profile)

        val currentSection = _ui.value.activeSection
        val safeSection = if (!profile.isAdmin && currentSection == AppSection.SETTINGS) AppSection.HOME else currentSection

        _ui.value = _ui.value.copy(
            activeProfile = profile,
            activeSection = safeSection,
            selectedTitle = null
        )

        ensureDomainAndLoadHome()
    }

    fun switchToProfilePicker() {
        if (JamManager.isActive()) {
            JamManager.leaveRoom(notify = true)
        }
        _ui.value = _ui.value.copy(
            profiles = db.listProfiles(),
            activeProfile = null,
            selectedTitle = null,
            pendingJamPlayRequest = null
        )
    }

    fun refreshProfileScopedData(profile: Profile? = _ui.value.activeProfile) {
        val p = profile ?: return
        val freshProfile = db.getProfile(p.id) ?: p
        val selected = _ui.value.selectedTitle
        val refreshedEpisodes = if (selected != null && selected.isTv && _ui.value.selectedEpisodes.isNotEmpty()) {
            val progressMap = db.getEpisodeProgressMap(freshProfile.id, selected.id)
            _ui.value.selectedEpisodes.map { ep ->
                val prog = progressMap[ep.id]
                if (prog != null) ep.copy(positionSec = prog.first, durationSec = prog.second) else ep
            }
        } else {
            _ui.value.selectedEpisodes
        }
        _ui.value = _ui.value.copy(
            profiles = db.listProfiles(),
            activeProfile = freshProfile,
            continueWatching = db.listContinueWatching(freshProfile.id),
            favorites = db.listFavorites(freshProfile.id),
            followedSeries = db.listFollowedSeries(freshProfile.id),
            notifications = db.listNotifications(freshProfile.id),
            unreadNotifications = db.unreadNotificationCount(freshProfile.id),
            selectedEpisodes = refreshedEpisodes
        )
    }

    fun setTheme(themeId: String) {
        val profile = _ui.value.activeProfile ?: return
        if (!profile.isAdmin && _ui.value.activeSection == AppSection.SETTINGS) return
        db.updateProfileTheme(profile.id, themeId)
        val refreshed = db.getProfile(profile.id) ?: profile.copy(theme = themeId)
        _ui.value = _ui.value.copy(
            activeProfile = refreshed,
            profiles = db.listProfiles(),
            toastMessage = "Tema aggiornato"
        )
    }

    fun setProfileAdmin(targetId: Long, makeAdmin: Boolean) {
        val actor = _ui.value.activeProfile ?: return
        db.setProfileAdmin(actor.id, targetId, makeAdmin)
            .onSuccess {
                refreshProfileScopedData(actor)
                showToast(if (makeAdmin) "Permessi Admin assegnati" else "Permessi Admin rimossi")
            }
            .onFailure { showToast(it.message ?: "Operazione non consentita") }
    }

    fun updateProfileDetails(targetId: Long, newName: String, color: String, parentalControl: Boolean) {
        val actor = _ui.value.activeProfile ?: return
        db.updateProfileDetails(actor.id, targetId, newName, color, parentalControl)
            .onSuccess {
                refreshProfileScopedData(actor)
                showToast("Profilo aggiornato")
            }
            .onFailure { showToast(it.message ?: "Errore aggiornamento") }
    }

    fun deleteProfile(targetId: Long) {
        val actor = _ui.value.activeProfile ?: return
        db.deleteProfile(actor.id, targetId)
            .onSuccess {
                refreshProfileScopedData(actor)
                showToast("Profilo eliminato")
            }
            .onFailure { showToast(it.message ?: "Impossibile eliminare") }
    }

    // ── Navigation ──────────────────────────────────────────────────────────────

    fun navigateTo(section: AppSection) {
        val profile = _ui.value.activeProfile
        if (section == AppSection.SETTINGS && profile?.isAdmin != true) {
            showToast("Le impostazioni sono accessibili solo ai profili Admin")
            return
        }
        if (section == AppSection.NOTIFICATIONS && profile != null) {
            db.markAllNotificationsRead(profile.id)
        }
        _ui.value = _ui.value.copy(
            activeSection = section,
            selectedTitle = null
        )
        refreshProfileScopedData()
    }

    // ── Domain & Home ───────────────────────────────────────────────────────────

    fun ensureDomainAndLoadHome(forceRediscover: Boolean = false) {
        viewModelScope.launch {
            var domain = _ui.value.domain
            val auto = _ui.value.autoRecoveryEnabled
            if (domain.isBlank() || forceRediscover) {
                if (!auto && domain.isBlank()) {
                    _ui.value = _ui.value.copy(
                        homeError = "Nessun dominio configurato. Un Admin può impostarlo o attivare l'auto-rilevamento."
                    )
                    return@launch
                }
                _ui.value = _ui.value.copy(
                    isDiscoveringDomain = true,
                    domainStatusMessage = "Ricerca dominio attivo in corso..."
                )
                val res = DomainRecoveryService.discoverWorkingDomain(
                    currentDomain = if (forceRediscover) "" else domain,
                    context = getApplication()
                )
                if (res.ok) {
                    domain = res.domain
                    db.setSetting("domain", domain)
                    FilmImageLoader.currentDomain = domain
                    client.cachedVersion = res.version
                    _ui.value = _ui.value.copy(
                        domain = domain,
                        isDiscoveringDomain = false,
                        domainStatusMessage = "Connesso a $domain"
                    )
                } else {
                    _ui.value = _ui.value.copy(
                        isDiscoveringDomain = false,
                        domainStatusMessage = res.error,
                        homeError = res.error
                    )
                    return@launch
                }
            }
            DohDns.prewarm(domain, "cdn.$domain", "vixcloud.co")
            loadHome(domain, _ui.value.mediaTypeFilter)
            pollFollowedSeries(domain)
        }
    }

    fun setMediaTypeFilter(filter: String) {
        if (_ui.value.mediaTypeFilter == filter) return
        _ui.value = _ui.value.copy(mediaTypeFilter = filter)
        val domain = _ui.value.domain
        if (domain.isNotBlank()) {
            loadHome(domain, filter)
        }
    }

    fun loadHome(domain: String = _ui.value.domain, filter: String = _ui.value.mediaTypeFilter) {
        if (domain.isBlank()) {
            ensureDomainAndLoadHome()
            return
        }
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(isHomeLoading = true, homeError = null)
            val profile = _ui.value.activeProfile
            val seeds = buildList {
                _ui.value.continueWatching.take(2).forEach {
                    add(TitleSummary(it.titleId, it.slug, it.titleName, it.mediaType))
                }
                _ui.value.favorites.take(2).forEach { add(it) }
            }.distinctBy { it.id }

            runCatching {
                client.fetchHome(domain, filter, seeds)
            }.onSuccess { data ->
                if (_ui.value.mediaTypeFilter != filter) return@onSuccess
                _ui.value = _ui.value.copy(
                    isHomeLoading = false,
                    homeData = data,
                    homeError = null
                )
                if (profile != null) refreshProfileScopedData(profile)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) return@onFailure
                if (_ui.value.autoRecoveryEnabled && _ui.value.homeData == null) {
                    _ui.value = _ui.value.copy(isDiscoveringDomain = true, domainStatusMessage = "Ripristino dominio...")
                    val recovered = DomainRecoveryService.discoverWorkingDomain("", getApplication())
                    if (recovered.ok) {
                        db.setSetting("domain", recovered.domain)
                        FilmImageLoader.currentDomain = recovered.domain
                        client.cachedVersion = recovered.version
                        _ui.value = _ui.value.copy(
                            domain = recovered.domain,
                            isDiscoveringDomain = false,
                            domainStatusMessage = "Dominio aggiornato: ${recovered.domain}"
                        )
                        runCatching { client.fetchHome(recovered.domain, filter, seeds) }
                            .onSuccess { d -> _ui.value = _ui.value.copy(isHomeLoading = false, homeData = d) }
                            .onFailure { e2 -> _ui.value = _ui.value.copy(isHomeLoading = false, homeError = e2.message) }
                        return@launch
                    }
                }
                val msg = err.message ?: "Errore caricamento catalogo"
                _ui.value = _ui.value.copy(
                    isHomeLoading = false,
                    isDiscoveringDomain = false,
                    homeError = msg,
                    toastMessage = if (_ui.value.homeData != null) msg else _ui.value.toastMessage
                )
            }
        }
    }

    fun setManualDomain(rawDomain: String) {
        val actor = _ui.value.activeProfile ?: return
        if (!actor.isAdmin) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isDiscoveringDomain = true, domainStatusMessage = "Verifica dominio in corso...")
            val res = DomainRecoveryService.verifyDomain(rawDomain, getApplication())
            if (res.ok) {
                db.setSetting("domain", res.domain)
                FilmImageLoader.currentDomain = res.domain
                client.cachedVersion = res.version
                _ui.value = _ui.value.copy(
                    domain = res.domain,
                    isDiscoveringDomain = false,
                    domainStatusMessage = "Dominio salvato: ${res.domain}",
                    toastMessage = "Dominio verificato: ${res.domain}"
                )
                loadHome(res.domain, _ui.value.mediaTypeFilter)
            } else {
                _ui.value = _ui.value.copy(
                    isDiscoveringDomain = false,
                    domainStatusMessage = "Verifica fallita: ${res.error}",
                    toastMessage = "Dominio non raggiungibile: ${res.error}"
                )
            }
        }
    }

    fun toggleAutoRecovery(enabled: Boolean) {
        val actor = _ui.value.activeProfile ?: return
        if (!actor.isAdmin) return
        db.setSetting("domain_auto_recovery", enabled.toString())
        _ui.value = _ui.value.copy(autoRecoveryEnabled = enabled)
    }

    // ── Search ──────────────────────────────────────────────────────────────────

    fun updateSearchQuery(q: String) {
        _ui.value = _ui.value.copy(searchQuery = q)
    }

    fun setSearchTypeFilter(filter: String) {
        _ui.value = _ui.value.copy(searchTypeFilter = filter)
        if (_ui.value.searchQuery.isNotBlank()) executeSearch(page = 1)
    }

    fun executeSearch(page: Int = 1) {
        val q = _ui.value.searchQuery.trim()
        val domain = _ui.value.domain
        if (q.isBlank() || domain.isBlank()) return

        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSearching = true, searchError = null)
            runCatching {
                client.search(domain, q, page, _ui.value.searchTypeFilter)
            }.onSuccess { res ->
                val merged = if (page <= 1) res.items else (_ui.value.searchResults + res.items).distinctBy { it.id }
                _ui.value = _ui.value.copy(
                    isSearching = false,
                    searchResults = merged,
                    searchPage = res.currentPage,
                    searchLastPage = res.lastPage
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    isSearching = false,
                    searchError = err.message ?: "Errore durante la ricerca"
                )
            }
        }
    }

    // ── Detail, Favorites, Series Follow & Polling ──────────────────────────────

    fun openTitleDetail(id: Long, slug: String, silent: Boolean = false) {
        val domain = _ui.value.domain
        if (domain.isBlank()) return
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            if (!silent) {
                _ui.value = _ui.value.copy(
                    isDetailLoading = true,
                    detailError = null,
                    selectedEpisodes = emptyList()
                )
            }
            runCatching {
                client.fetchTitleDetail(domain, id, slug)
            }.onSuccess { detail ->
                val activeId = _ui.value.activeProfile?.id
                val cwItem = _ui.value.continueWatching.firstOrNull { it.titleId == detail.id }
                    ?: activeId?.let { db.listContinueWatching(it).firstOrNull { c -> c.titleId == detail.id } }
                val initialSeason = if (detail.isTv && cwItem != null && cwItem.season > 0 &&
                    detail.seasons.any { it.number == cwItem.season }
                ) {
                    cwItem.season
                } else {
                    detail.seasons.firstOrNull()?.number ?: 1
                }
                _ui.value = _ui.value.copy(
                    selectedTitle = detail,
                    selectedSeasonNumber = initialSeason,
                    isDetailLoading = false
                )
                if (detail.isTv) {
                    loadSeasonEpisodes(detail.id, detail.slug, initialSeason)
                }
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                if (!silent) {
                    _ui.value = _ui.value.copy(
                        isDetailLoading = false,
                        detailError = err.message ?: "Impossibile aprire la scheda"
                    )
                }
            }
        }
    }

    fun closeTitleDetail() {
        _ui.value = _ui.value.copy(selectedTitle = null, selectedEpisodes = emptyList(), detailError = null)
    }

    fun loadSeasonEpisodes(tvId: Long, slug: String, seasonNumber: Int) {
        val domain = _ui.value.domain
        val profileId = _ui.value.activeProfile?.id ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isEpisodesLoading = true, selectedSeasonNumber = seasonNumber)
            runCatching {
                client.fetchSeasonEpisodes(domain, tvId, slug, seasonNumber)
            }.onSuccess { eps ->
                val progressMap = db.getEpisodeProgressMap(profileId, tvId)
                val hydrated = eps.map { ep ->
                    val prog = progressMap[ep.id]
                    if (prog != null) ep.copy(positionSec = prog.first, durationSec = prog.second) else ep
                }
                _ui.value = _ui.value.copy(
                    isEpisodesLoading = false,
                    selectedEpisodes = hydrated
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(isEpisodesLoading = false, toastMessage = err.message)
            }
        }
    }

    fun toggleFavorite(detail: TitleDetail) {
        val profile = _ui.value.activeProfile ?: return
        val summary = TitleSummary(
            id = detail.id,
            slug = detail.slug,
            name = detail.name,
            type = detail.type,
            score = detail.score,
            year = detail.year,
            posterUrl = detail.posterUrl
        )
        val added = db.toggleFavorite(profile.id, summary)
        refreshProfileScopedData(profile)
        showToast(if (added) "Aggiunto ai Preferiti" else "Rimosso dai Preferiti")
    }

    fun toggleFollowSeries(detail: TitleDetail) {
        val profile = _ui.value.activeProfile ?: return
        val maxSeason = detail.seasons.maxOfOrNull { it.number } ?: _ui.value.selectedSeasonNumber
        val maxEp = _ui.value.selectedEpisodes.maxOfOrNull { it.number } ?: 0
        val followed = db.toggleSeriesFollow(
            profileId = profile.id,
            titleId = detail.id,
            slug = detail.slug,
            name = detail.name,
            posterUrl = detail.posterUrl,
            lastSeason = maxSeason,
            lastEpisode = maxEp
        )
        refreshProfileScopedData(profile)
        showToast(if (followed) "Serie seguita: riceverai avvisi per nuovi episodi" else "Serie rimossa dai seguiti")
    }

    fun removeContinueItem(titleId: Long) {
        val profile = _ui.value.activeProfile ?: return
        db.removeContinueItem(profile.id, titleId)
        refreshProfileScopedData(profile)
        showToast("Rimosso da Continua a guardare")
    }

    private fun pollFollowedSeries(domain: String) {
        val profile = _ui.value.activeProfile ?: return
        val watches = db.listFollowedSeries(profile.id)
        if (watches.isEmpty()) return
        viewModelScope.launch {
            val updates = client.checkSeriesUpdates(domain, watches)
            if (updates.isNotEmpty()) {
                for ((watch, newSeason, newEp) in updates) {
                    val code = "S%02dE%02d".format(newSeason, newEp)
                    db.addNotification(
                        profileId = profile.id,
                        titleId = watch.titleId,
                        slug = watch.slug,
                        titleName = watch.name,
                        message = "Nuovo episodio disponibile: $code"
                    )
                    db.updateSeriesWatermark(profile.id, watch.titleId, newSeason, newEp)
                }
                refreshProfileScopedData(profile)
            }
        }
    }

    // ── Launch Player & JAM Watch Party ────────────────────────────────────────

    fun dismissJamPlayPrompt() {
        _ui.value = _ui.value.copy(pendingJamPlayRequest = null)
    }

    fun confirmJamWatchSolo() {
        val req = _ui.value.pendingJamPlayRequest ?: return
        _ui.value = _ui.value.copy(pendingJamPlayRequest = null)
        playTitle(
            titleId = req.titleId,
            slug = req.slug,
            titleName = req.titleName,
            mediaType = req.mediaType,
            posterUrl = req.posterUrl,
            episodeId = req.episodeId,
            season = req.season,
            episode = req.episode,
            episodeName = req.episodeName,
            overrideResumeSec = req.overrideResumeSec,
            jamBypassParty = true
        )
    }

    fun confirmJamWatchParty() {
        val req = _ui.value.pendingJamPlayRequest ?: return
        val profile = _ui.value.activeProfile ?: return
        _ui.value = _ui.value.copy(pendingJamPlayRequest = null)
        val savedPos = req.overrideResumeSec ?: db.getProgress(profile.id, req.titleId, req.episodeId)?.positionSec ?: 0L
        val proposalId = JamManager.proposeMedia(
            JamProposalMedia(
                type = req.mediaType,
                id = req.titleId,
                slug = req.slug,
                title = req.titleName,
                episodeId = req.episodeId,
                season = if (req.season > 0) req.season else if (req.mediaType == "tv") 1 else 0,
                episodeNumber = req.episode,
                episodeTitle = req.episodeName,
                poster = req.posterUrl,
                startTimeSec = savedPos
            )
        )
        launchResolvedStream(
            titleId = req.titleId,
            slug = req.slug,
            titleName = req.titleName,
            mediaType = req.mediaType,
            posterUrl = req.posterUrl,
            episodeId = req.episodeId,
            season = req.season,
            episode = req.episode,
            episodeName = req.episodeName,
            overrideResumeSec = savedPos,
            jamPendingParty = proposalId != null,
            jamProposalId = proposalId
        )
    }

    fun acceptAndJoinJamProposal() {
        val accepted = JamManager.acceptIncomingProposal() ?: return
        val m = accepted.media
        launchResolvedStream(
            titleId = m.id,
            slug = m.slug,
            titleName = m.title,
            mediaType = m.type,
            posterUrl = m.poster,
            episodeId = m.episodeId,
            season = m.season,
            episode = m.episodeNumber,
            episodeName = m.episodeTitle,
            overrideResumeSec = m.startTimeSec,
            jamPendingParty = true,
            jamProposalId = accepted.proposalId
        )
    }

    fun rejectJamProposal() {
        JamManager.rejectIncomingProposal()
    }

    fun playTitle(
        titleId: Long,
        slug: String,
        titleName: String,
        mediaType: String,
        posterUrl: String,
        episodeId: Long = 0L,
        season: Int = 0,
        episode: Int = 0,
        episodeName: String = "",
        overrideResumeSec: Long? = null,
        jamBypassParty: Boolean = false
    ) {
        val domain = _ui.value.domain
        val profile = _ui.value.activeProfile ?: return
        if (domain.isBlank()) return

        if (!jamBypassParty && JamManager.hasConnectedPeers()) {
            _ui.value = _ui.value.copy(
                pendingJamPlayRequest = PendingJamPlayRequest(
                    titleId = titleId,
                    slug = slug,
                    titleName = titleName,
                    mediaType = mediaType,
                    posterUrl = posterUrl,
                    episodeId = episodeId,
                    season = season,
                    episode = episode,
                    episodeName = episodeName,
                    overrideResumeSec = overrideResumeSec,
                    peersCount = JamManager.state.value.peers.size
                )
            )
            return
        }

        launchResolvedStream(
            titleId = titleId,
            slug = slug,
            titleName = titleName,
            mediaType = mediaType,
            posterUrl = posterUrl,
            episodeId = episodeId,
            season = season,
            episode = episode,
            episodeName = episodeName,
            overrideResumeSec = overrideResumeSec,
            jamPendingParty = false,
            jamProposalId = null
        )
    }

    private fun launchResolvedStream(
        titleId: Long,
        slug: String,
        titleName: String,
        mediaType: String,
        posterUrl: String,
        episodeId: Long,
        season: Int,
        episode: Int,
        episodeName: String,
        overrideResumeSec: Long?,
        jamPendingParty: Boolean,
        jamProposalId: String?
    ) {
        val domain = _ui.value.domain
        val profile = _ui.value.activeProfile ?: return
        if (domain.isBlank()) {
            if (jamPendingParty) JamManager.onPlayerClosed()
            return
        }
        JamManager.setActiveDomain(domain)

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(isPreparingStream = true)
            runCatching {
                client.resolveStream(
                    domain = domain,
                    titleId = titleId,
                    slug = slug,
                    titleName = titleName,
                    mediaType = mediaType,
                    episodeId = episodeId,
                    season = season,
                    episode = episode,
                    episodeName = episodeName,
                    posterUrl = posterUrl
                )
            }.onSuccess { stream ->
                _ui.value = _ui.value.copy(isPreparingStream = false)
                val savedPos = overrideResumeSec ?: db.getProgress(profile.id, stream.titleId, stream.episodeId)?.positionSec ?: 0L
                JamManager.announceMedia(
                    JamRemoteMedia(
                        id = stream.titleId,
                        slug = stream.slug,
                        title = stream.titleName,
                        mediaType = stream.mediaType,
                        season = stream.season,
                        episode = stream.episode
                    )
                )
                val app = getApplication<Application>()
                val intent = Intent(app, PlayerActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(PlayerActivity.EXTRA_PLAYLIST_URL, stream.playlistUrl)
                    putExtra(PlayerActivity.EXTRA_REFERER, stream.referer)
                    putExtra(PlayerActivity.EXTRA_USER_AGENT, stream.userAgent)
                    putExtra(PlayerActivity.EXTRA_DOMAIN, domain)
                    putExtra(PlayerActivity.EXTRA_PROFILE_ID, profile.id)
                    putExtra(PlayerActivity.EXTRA_TITLE_ID, stream.titleId)
                    putExtra(PlayerActivity.EXTRA_SLUG, stream.slug)
                    putExtra(PlayerActivity.EXTRA_TITLE_NAME, stream.titleName)
                    putExtra(PlayerActivity.EXTRA_MEDIA_TYPE, stream.mediaType)
                    putExtra(PlayerActivity.EXTRA_EPISODE_ID, stream.episodeId)
                    putExtra(PlayerActivity.EXTRA_SEASON, stream.season)
                    putExtra(PlayerActivity.EXTRA_EPISODE, stream.episode)
                    putExtra(PlayerActivity.EXTRA_EPISODE_NAME, stream.episodeName)
                    putExtra(PlayerActivity.EXTRA_POSTER_URL, stream.posterUrl)
                    putExtra(PlayerActivity.EXTRA_RESUME_SEC, savedPos)
                    putExtra(PlayerActivity.EXTRA_NEXT_EP_ID, stream.nextEpisodeId ?: 0L)
                    putExtra(PlayerActivity.EXTRA_NEXT_SEASON, stream.nextSeason ?: 0)
                    putExtra(PlayerActivity.EXTRA_NEXT_EP_NUM, stream.nextEpisodeNumber ?: 0)
                    putExtra(PlayerActivity.EXTRA_NEXT_EP_NAME, stream.nextEpisodeName.orEmpty())
                    putExtra(PlayerActivity.EXTRA_JAM_PENDING_PARTY, jamPendingParty)
                    putExtra(PlayerActivity.EXTRA_JAM_PROPOSAL_ID, jamProposalId.orEmpty())
                }
                app.startActivity(intent)
                // Ensure returning from PlayerActivity lands on the title description screen
                if (_ui.value.selectedTitle?.id != stream.titleId) {
                    openTitleDetail(stream.titleId, stream.slug, silent = true)
                }
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                if (jamPendingParty) {
                    JamManager.onPlayerClosed()
                }
                _ui.value = _ui.value.copy(
                    isPreparingStream = false,
                    toastMessage = "Errore avvio streaming: ${err.message}"
                )
            }
        }
    }
}
