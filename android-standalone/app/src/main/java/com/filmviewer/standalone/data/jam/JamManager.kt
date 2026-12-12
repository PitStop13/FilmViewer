package com.filmviewer.standalone.data.jam

import com.filmviewer.standalone.data.network.SharedNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random

data class JamPeer(
    val clientId: String,
    val nickname: String,
    val isHost: Boolean,
    val isPlaying: Boolean = false,
    val currentTimeSec: Double = 0.0,
    val latencyMs: Long? = null,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class JamRemoteMedia(
    val title: String,
    val mediaType: String,
    val id: Long,
    val slug: String = "",
    val season: Int = 1,
    val episode: Int = 0
)

enum class JamParticipantStatus {
    PENDING,
    ACCEPTED,
    LOADING,
    READY,
    DECLINED
}

data class JamProposalMedia(
    val type: String,
    val id: Long,
    val slug: String = "",
    val title: String,
    val episodeId: Long = 0L,
    val season: Int = 1,
    val episodeNumber: Int = 0,
    val episodeTitle: String = "",
    val poster: String = "",
    val startTimeSec: Long = 0L
)

data class JamActiveParty(
    val proposalId: String,
    val media: JamProposalMedia,
    val isInitiator: Boolean,
    val initiatorId: String,
    val initiatorNick: String,
    val participants: Map<String, JamParticipantStatus> = emptyMap(),
    val localReady: Boolean = false,
    val statusDetail: String = ""
)

data class JamIncomingProposal(
    val proposalId: String,
    val fromClientId: String,
    val fromNickname: String,
    val roomCode: String,
    val media: JamProposalMedia
)

data class JamUiState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val reconnecting: Boolean = false,
    val roomCode: String = "",
    val isHost: Boolean = false,
    val nickname: String = "Ospite",
    val brokerLabel: String = "",
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val peers: Map<String, JamPeer> = emptyMap(),
    val remoteMedia: JamRemoteMedia? = null,
    val driftThresholdSec: Double = 1.5,
    val showToasts: Boolean = true,
    val activeParty: JamActiveParty? = null,
    val incomingProposal: JamIncomingProposal? = null,
    val countdownValue: String? = null
) {
    val formattedRoomCode: String
        get() = if (roomCode.length == 6) "#${roomCode.substring(0, 3)} ${roomCode.substring(3)}" else roomCode
}

sealed class JamCommand {
    data class RemotePlayPause(val playing: Boolean, val timeSec: Double, val fromNick: String) : JamCommand()
    data class RemoteSeek(val timeSec: Double, val playing: Boolean? = null, val fromNick: String) : JamCommand()
    data class PartyStartPlayback(val proposalId: String, val targetTimeSec: Double) : JamCommand()
    data class PartyCancelled(val proposalId: String, val reason: String) : JamCommand()
    data class Toast(val message: String) : JamCommand()
}

/**
 * Pure protocol/drift helpers exposed cleanly so JVM unit tests can verify JAM rules
 * (room code formatting, peer pruning, drift detection, proposal/party cleanup).
 */
internal object JamProtocolSupport {
    const val PEER_STALE_TIMEOUT_MS = 22_000L

    fun normalizeRoomCode(raw: String): String = raw.filter { it.isDigit() }.take(6)

    fun formatRoomCode(raw: String): String {
        val clean = normalizeRoomCode(raw)
        return if (clean.length == 6) "#${clean.substring(0, 3)} ${clean.substring(3)}" else clean
    }

    fun shouldCorrectDrift(
        remotePlaying: Boolean,
        localPlaying: Boolean,
        remoteTimeSec: Double,
        localTimeSec: Double,
        driftThresholdSec: Double,
        nowMs: Long,
        lastDriftFixMs: Long
    ): Boolean {
        if (!remotePlaying || !localPlaying) return false
        if (nowMs - lastDriftFixMs < 2_500L) return false
        return abs(remoteTimeSec - localTimeSec) > driftThresholdSec
    }

    fun pruneStalePeers(peers: Map<String, JamPeer>, nowMs: Long): Pair<Map<String, JamPeer>, List<JamPeer>> {
        if (peers.isEmpty()) return peers to emptyList()
        val removed = mutableListOf<JamPeer>()
        val kept = LinkedHashMap<String, JamPeer>(peers.size)
        for ((id, peer) in peers) {
            if (nowMs - peer.lastSeenMs > PEER_STALE_TIMEOUT_MS) {
                removed += peer
            } else {
                kept[id] = peer
            }
        }
        return if (removed.isEmpty()) peers to emptyList() else kept to removed
    }

    fun parseProposalMedia(mediaJson: JSONObject?, activeDomain: String = ""): JamProposalMedia? {
        if (mediaJson == null) return null
        val id = mediaJson.optString("id").trim().toLongOrNull() ?: mediaJson.optLong("id", 0L)
        if (id <= 0L) return null
        val type = mediaJson.optString("type", "movie").lowercase().let {
            if (it == "film") "movie" else it
        }
        val title = mediaJson.optString("title", "Titolo").ifBlank { "Titolo" }
        val rawPoster = mediaJson.optString("poster", "")
        val poster = resolvePosterUrl(rawPoster, activeDomain)
        val epId = mediaJson.optString("episodeId").trim().toLongOrNull() ?: mediaJson.optLong("episodeId", 0L)
        val season = mediaJson.optInt("season", if (type == "tv") 1 else 0)
        val epNum = mediaJson.optInt("episodeNumber", 0)
        val epTitle = mediaJson.optString("episodeTitle", "")
        val startSec = mediaJson.optDouble("startTime", 0.0).toLong().coerceAtLeast(0L)
        return JamProposalMedia(
            type = type,
            id = id,
            slug = mediaJson.optString("slug", ""),
            title = title,
            episodeId = epId,
            season = season,
            episodeNumber = epNum,
            episodeTitle = epTitle,
            poster = poster,
            startTimeSec = startSec
        )
    }

    fun resolvePosterUrl(rawPoster: String, activeDomain: String): String {
        val clean = rawPoster.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val domainClean = activeDomain.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
        if (domainClean.isBlank()) return ""
        val filename = when {
            clean.startsWith("/api/image/") -> clean.removePrefix("/api/image/")
            clean.startsWith("api/image/") -> clean.removePrefix("api/image/")
            clean.contains("/") -> clean.substringAfterLast("/")
            else -> clean
        }
        if (filename.isBlank()) return ""
        val host = if (domainClean.startsWith("cdn.")) domainClean else "cdn.$domainClean"
        return "https://$host/images/$filename"
    }

    fun areAllAcceptedPeersReady(
        participants: Map<String, JamParticipantStatus>,
        initiatorLocalReady: Boolean
    ): Boolean {
        if (!initiatorLocalReady) return false
        if (participants.isEmpty()) return false
        if (participants.values.any { it == JamParticipantStatus.PENDING || it == JamParticipantStatus.LOADING || it == JamParticipantStatus.ACCEPTED }) {
            return false
        }
        return participants.values.any { it == JamParticipantStatus.READY }
    }
}

object JamManager {
    private data class Broker(val name: String, val url: String)

    private val brokers = listOf(
        Broker("HiveMQ", "wss://broker.hivemq.com:8884/mqtt"),
        Broker("EMQX", "wss://broker.emqx.io:8084/mqtt")
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Reuse SharedNetwork baseClient so DohDns + ConnectionPool apply to MQTT WSS too
    private val wsClient: OkHttpClient by lazy {
        SharedNetwork.baseClient.newBuilder()
            .connectTimeout(9, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val clientId: String = "fv_and_${UUID.randomUUID().toString().replace("-", "").take(6)}"

    private val _state = MutableStateFlow(JamUiState())
    val state: StateFlow<JamUiState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<JamCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<JamCommand> = _commands.asSharedFlow()

    @Volatile
    private var socket: WebSocket? = null
    @Volatile
    private var connectGen: Long = 0L
    @Volatile
    private var intentionalDisconnect: Boolean = false
    @Volatile
    private var hasSubscribedOnce: Boolean = false
    @Volatile
    private var packetSeq = 1
    @Volatile
    private var lastDriftFixMs = 0L
    @Volatile
    private var activeDomain: String = ""

    private var loopJob: Job? = null
    private var connectTimeoutJob: Job? = null
    private var reconnectJob: Job? = null
    private var countdownJob: Job? = null

    @Volatile
    private var playerStateProvider: (() -> Pair<Boolean, Double>)? = null

    fun setActiveDomain(domain: String) {
        if (domain.isNotBlank()) activeDomain = domain
    }

    fun isActive(): Boolean {
        val cur = _state.value
        return cur.connected || cur.connecting || cur.reconnecting
    }

    fun hasConnectedPeers(): Boolean {
        val cur = _state.value
        return cur.connected && cur.peers.isNotEmpty()
    }

    fun isInPartyOrCountdown(): Boolean {
        val cur = _state.value
        return cur.activeParty != null || cur.countdownValue != null
    }

    fun setNickname(name: String) {
        val clean = name.trim().take(24).ifBlank { "Ospite" }
        _state.value = _state.value.copy(nickname = clean)
        if (_state.value.connected) {
            sendAction("NICK_CHANGE", JSONObject().put("nickname", clean))
        }
    }

    fun setDriftThreshold(seconds: Double) {
        val safe = seconds.coerceIn(0.5, 5.0)
        _state.value = _state.value.copy(driftThresholdSec = safe)
    }

    fun setShowToasts(enabled: Boolean) {
        _state.value = _state.value.copy(showToasts = enabled)
    }

    fun createRoom(nickname: String? = null) {
        val code = Random.nextInt(100_000, 1_000_000).toString()
        joinRoom(code, isHost = true, nickname = nickname)
    }

    fun joinRoom(rawCode: String, isHost: Boolean = false, nickname: String? = null) {
        val code = JamProtocolSupport.normalizeRoomCode(rawCode)
        if (code.length != 6) {
            _state.value = _state.value.copy(errorMessage = "Inserisci un codice stanza a 6 cifre valido.")
            return
        }
        val nick = nickname?.trim()?.take(24)?.ifBlank { null } ?: _state.value.nickname
        leaveRoom(notify = true)

        intentionalDisconnect = false
        hasSubscribedOnce = false
        val gen = ++connectGen

        _state.value = JamUiState(
            connecting = true,
            roomCode = code,
            isHost = isHost,
            nickname = nick,
            driftThresholdSec = _state.value.driftThresholdSec,
            showToasts = _state.value.showToasts,
            statusMessage = "Connessione alla stanza ${JamProtocolSupport.formatRoomCode(code)}..."
        )
        connectBroker(code = code, brokerIndex = 0, gen = gen, isReconnect = false)
    }

    private fun connectBroker(code: String, brokerIndex: Int, gen: Long, isReconnect: Boolean) {
        if (gen != connectGen || intentionalDisconnect) return
        if (brokerIndex >= brokers.size) {
            if (isReconnect && _state.value.roomCode == code) {
                scheduleReconnect(code = code, gen = gen, delayMs = 4_000L)
            } else {
                _state.value = _state.value.copy(
                    connected = false,
                    connecting = false,
                    reconnecting = false,
                    errorMessage = "Impossibile connettersi ai server JAM. Controlla la rete e riprova.",
                    statusMessage = "Connessione fallita"
                )
            }
            return
        }

        val broker = brokers[brokerIndex]
        _state.value = _state.value.copy(
            connecting = !isReconnect,
            reconnecting = isReconnect,
            brokerLabel = broker.name,
            errorMessage = null,
            statusMessage = if (isReconnect) {
                "Riconnessione via ${broker.name}..."
            } else {
                "Connessione a ${broker.name}..."
            }
        )

        val request = Request.Builder()
            .url(broker.url)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()

        val topic = "filmviewer/jam/v1/$code"
        val decoder = MqttWebSocketCodec.StreamDecoder()
        var ackedForThisSocket = false

        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(8_000L)
            if (!ackedForThisSocket && gen == connectGen && !intentionalDisconnect) {
                try { socket?.cancel() } catch (_: Exception) {}
                connectBroker(code, brokerIndex + 1, gen, isReconnect)
            }
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != connectGen || intentionalDisconnect) {
                    webSocket.close(1000, "stale")
                    return
                }
                socket = webSocket
                val willJson = JSONObject()
                    .put("type", "LEAVE")
                    .put("clientId", clientId)
                    .put("nickname", _state.value.nickname)
                    .put("roomCode", code)
                    .put("sentAt", System.currentTimeMillis())
                    .toString()
                webSocket.send(
                    MqttWebSocketCodec.encodeConnect(
                        clientId = clientId,
                        willTopic = topic,
                        willPayload = willJson,
                        keepAliveSec = 25
                    )
                )
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (gen != connectGen || intentionalDisconnect) return
                val packets = decoder.feed(bytes.toByteArray())
                for (pkt in packets) {
                    when (pkt.type) {
                        MqttWebSocketCodec.TYPE_CONNACK -> {
                            val rc = MqttWebSocketCodec.connackReturnCode(pkt)
                            if (rc == 0) {
                                val pid = (packetSeq++ and 0x7FFF).coerceAtLeast(1)
                                webSocket.send(MqttWebSocketCodec.encodeSubscribe(pid, topic))
                            } else {
                                connectTimeoutJob?.cancel()
                                try { webSocket.close(1000, "connack_$rc") } catch (_: Exception) {}
                                connectBroker(code, brokerIndex + 1, gen, isReconnect)
                                return
                            }
                        }
                        MqttWebSocketCodec.TYPE_SUBACK -> {
                            ackedForThisSocket = true
                            hasSubscribedOnce = true
                            connectTimeoutJob?.cancel()
                            val cur = _state.value
                            _state.value = cur.copy(
                                connected = true,
                                connecting = false,
                                reconnecting = false,
                                brokerLabel = broker.name,
                                errorMessage = null,
                                statusMessage = if (cur.isHost) {
                                    "Stanza attiva (${broker.name})"
                                } else {
                                    "Connesso a ${_state.value.formattedRoomCode} (${broker.name})"
                                }
                            )
                            startLoops(gen)
                            sendAction("JOIN", JSONObject().put("isHost", _state.value.isHost))
                            emitToast(
                                if (isReconnect) "Riconnesso alla stanza ${cur.formattedRoomCode}"
                                else "Connesso alla JAM ${cur.formattedRoomCode}"
                            )
                        }
                        MqttWebSocketCodec.TYPE_PUBLISH -> {
                            if (pkt.packetId > 0) {
                                webSocket.send(MqttWebSocketCodec.encodePubAck(pkt.packetId))
                            }
                            if (pkt.payload.isNotEmpty()) {
                                handleIncomingJson(pkt.payload)
                            }
                        }
                        MqttWebSocketCodec.TYPE_PINGRESP -> {
                            // Keepalive acknowledged by broker
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != connectGen || intentionalDisconnect || socket != webSocket) return
                connectTimeoutJob?.cancel()
                if (!ackedForThisSocket) {
                    connectBroker(code, brokerIndex + 1, gen, isReconnect)
                } else {
                    loopJob?.cancel()
                    _state.value = _state.value.copy(
                        connected = false,
                        connecting = false,
                        reconnecting = true,
                        statusMessage = "Connessione interrotta. Riconnessione..."
                    )
                    scheduleReconnect(code, gen, 1_500L)
                }
            }

            override fun onClosed(webSocket: WebSocket, codeClose: Int, reason: String) {
                if (gen != connectGen || intentionalDisconnect || socket != webSocket) return
                connectTimeoutJob?.cancel()
                loopJob?.cancel()
                if (hasSubscribedOnce && _state.value.roomCode == code) {
                    _state.value = _state.value.copy(
                        connected = false,
                        connecting = false,
                        reconnecting = true,
                        statusMessage = "Socket chiuso. Riconnessione..."
                    )
                    scheduleReconnect(code, gen, 2_000L)
                }
            }
        }

        try {
            socket?.cancel()
        } catch (_: Exception) {}
        socket = wsClient.newWebSocket(request, listener)
    }

    private fun scheduleReconnect(code: String, gen: Long, delayMs: Long) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (gen == connectGen && !intentionalDisconnect && _state.value.roomCode == code) {
                connectBroker(code = code, brokerIndex = 0, gen = gen, isReconnect = true)
            }
        }
    }

    private fun startLoops(gen: Long) {
        loopJob?.cancel()
        loopJob = scope.launch {
            var tickCount = 0
            while (isActive && gen == connectGen && _state.value.connected && !intentionalDisconnect) {
                delay(2_500L)
                tickCount++
                val now = System.currentTimeMillis()

                // Prune peers silent > 22s so nobody stays stuck waiting on a dropped client
                val cur = _state.value
                val (kept, removed) = JamProtocolSupport.pruneStalePeers(cur.peers, now)
                if (removed.isNotEmpty()) {
                    _state.value = _state.value.copy(peers = kept)
                    for (gone in removed) {
                        emitToast("${gone.nickname} si è disconnesso")
                        handlePeerRemoved(gone.clientId, gone.nickname)
                    }
                }

                // Periodic TICK while watching (never during party wait/countdown)
                if (!isInPartyOrCountdown()) {
                    val prov = playerStateProvider?.invoke()
                    if (prov != null && prov.first) {
                        sendAction(
                            "TICK",
                            JSONObject()
                                .put("time", prov.second)
                                .put("playing", true)
                        )
                    }
                }

                // Every 10 seconds: MQTT keepalive PINGREQ + JAM latency PING
                if (tickCount % 4 == 0) {
                    val ws = socket
                    if (ws != null) {
                        try {
                            ws.send(MqttWebSocketCodec.encodePingReq())
                            sendAction("PING", JSONObject().put("t", System.currentTimeMillis()))
                        } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    fun attachPlayerProvider(provider: (() -> Pair<Boolean, Double>)?) {
        playerStateProvider = provider
    }

    fun sendPlayback(type: String, timeSec: Double, playing: Boolean? = null) {
        if (!_state.value.connected) return
        // Suppress playback control events while party sync countdown or waiting screen is active
        if (isInPartyOrCountdown() && (type == "PLAY" || type == "PAUSE" || type == "TICK")) return
        val data = JSONObject().put("time", timeSec.coerceAtLeast(0.0))
        if (playing != null) data.put("playing", playing)
        sendAction(type, data)
    }

    fun announceMedia(media: JamRemoteMedia) {
        announceMedia(
            title = media.title,
            mediaType = media.mediaType,
            id = media.id,
            slug = media.slug,
            season = media.season,
            episode = media.episode
        )
    }

    fun announceMedia(
        title: String,
        mediaType: String,
        id: Long,
        slug: String = "",
        season: Int = 1,
        episode: Int = 0
    ) {
        val remote = JamRemoteMedia(
            title = title,
            mediaType = mediaType,
            id = id,
            slug = slug,
            season = season,
            episode = episode
        )
        _state.value = _state.value.copy(remoteMedia = remote)
        if (!_state.value.connected) return
        val data = JSONObject()
            .put("title", title)
            .put("mediaType", mediaType)
            .put("id", id)
            .put("slug", slug)
            .put("season", season)
            .put("episode", episode)
        sendAction("MEDIA_ANNOUNCE", data)
    }

    /**
     * Proposes synchronized Watch Party playback to all connected peers in the room.
     * Matches `jam.js:proposeMedia` wire format cleanly.
     */
    fun proposeMedia(media: JamProposalMedia): String? {
        val cur = _state.value
        if (!cur.connected || cur.peers.isEmpty()) return null

        countdownJob?.cancel()
        val proposalId = "p_${System.currentTimeMillis()}_${Random.nextInt(1000, 9999)}"
        val initialParticipants = LinkedHashMap<String, JamParticipantStatus>(cur.peers.size)
        for (peerId in cur.peers.keys) {
            initialParticipants[peerId] = JamParticipantStatus.PENDING
        }

        val active = JamActiveParty(
            proposalId = proposalId,
            media = media,
            isInitiator = true,
            initiatorId = clientId,
            initiatorNick = cur.nickname,
            participants = initialParticipants,
            localReady = false,
            statusDetail = "Proposta inviata, in attesa dei partecipanti..."
        )
        val remoteMedia = JamRemoteMedia(
            title = media.title,
            mediaType = media.type,
            id = media.id,
            slug = media.slug,
            season = media.season,
            episode = media.episodeNumber
        )
        _state.value = cur.copy(
            activeParty = active,
            incomingProposal = null,
            countdownValue = null,
            remoteMedia = remoteMedia
        )

        val mediaObj = JSONObject()
            .put("type", media.type)
            .put("id", media.id)
            .put("slug", media.slug)
            .put("title", media.title)
            .put("episodeId", media.episodeId)
            .put("season", media.season)
            .put("episodeNumber", media.episodeNumber)
            .put("episodeTitle", media.episodeTitle)
            .put("poster", media.poster)
            .put("startTime", media.startTimeSec)

        sendAction(
            "PARTY_PROPOSAL",
            JSONObject()
                .put("proposalId", proposalId)
                .put("media", mediaObj)
        )
        return proposalId
    }

    fun acceptIncomingProposal(): JamIncomingProposal? {
        val proposal = _state.value.incomingProposal ?: return null
        countdownJob?.cancel()

        val active = JamActiveParty(
            proposalId = proposal.proposalId,
            media = proposal.media,
            isInitiator = false,
            initiatorId = proposal.fromClientId,
            initiatorNick = proposal.fromNickname,
            participants = emptyMap(),
            localReady = false,
            statusDetail = "Caricamento streaming..."
        )
        _state.value = _state.value.copy(
            incomingProposal = null,
            activeParty = active,
            countdownValue = null,
            remoteMedia = JamRemoteMedia(
                title = proposal.media.title,
                mediaType = proposal.media.type,
                id = proposal.media.id,
                slug = proposal.media.slug,
                season = proposal.media.season,
                episode = proposal.media.episodeNumber
            )
        )

        sendAction(
            "PARTY_RESPONSE",
            JSONObject()
                .put("proposalId", proposal.proposalId)
                .put("accepted", true)
        )
        return proposal
    }

    fun rejectIncomingProposal() {
        val proposal = _state.value.incomingProposal ?: return
        _state.value = _state.value.copy(incomingProposal = null)
        sendAction(
            "PARTY_RESPONSE",
            JSONObject()
                .put("proposalId", proposal.proposalId)
                .put("accepted", false)
        )
    }

    fun notifyPlayerReady(proposalId: String? = null) {
        val party = _state.value.activeParty ?: return
        if (!proposalId.isNullOrBlank() && party.proposalId != proposalId) return

        val updated = party.copy(
            localReady = true,
            statusDetail = if (party.isInitiator) {
                "Sei pronto! In attesa degli altri partecipanti..."
            } else {
                "Pronto! In attesa che ${party.initiatorNick} avvii la visione..."
            }
        )
        _state.value = _state.value.copy(activeParty = updated)

        if (party.isInitiator) {
            checkPartyAllReady()
        } else {
            sendAction("PARTY_READY", JSONObject().put("proposalId", party.proposalId))
        }
    }

    fun startNow() {
        val party = _state.value.activeParty ?: return
        if (!party.isInitiator) return
        if (_state.value.countdownValue != null) return

        sendAction(
            "PARTY_START",
            JSONObject()
                .put("proposalId", party.proposalId)
                .put("countdownSec", 3)
        )
        runCountdown(seconds = 3, proposalId = party.proposalId, targetTimeSec = party.media.startTimeSec.toDouble())
    }

    fun cancelParty(notifyRemote: Boolean = true) {
        countdownJob?.cancel()
        countdownJob = null
        val cur = _state.value
        val party = cur.activeParty
        val incoming = cur.incomingProposal

        _state.value = cur.copy(
            activeParty = null,
            incomingProposal = null,
            countdownValue = null
        )

        if (notifyRemote && cur.connected) {
            if (party != null) {
                if (party.isInitiator) {
                    sendAction("PARTY_CANCEL", JSONObject().put("proposalId", party.proposalId))
                } else {
                    sendAction(
                        "PARTY_RESPONSE",
                        JSONObject()
                            .put("proposalId", party.proposalId)
                            .put("accepted", false)
                    )
                }
            } else if (incoming != null) {
                sendAction(
                    "PARTY_RESPONSE",
                    JSONObject()
                        .put("proposalId", incoming.proposalId)
                        .put("accepted", false)
                )
            }
        }
    }

    /**
     * Called whenever PlayerActivity exits, errors out, or user leaves watch party mode.
     * Guarantees neither initiator nor remote peers remain frozen on a waiting screen.
     */
    fun onPlayerClosed() {
        playerStateProvider = null
        if (_state.value.activeParty != null || _state.value.countdownValue != null) {
            cancelParty(notifyRemote = true)
        }
    }

    fun forceSync() {
        val cur = _state.value
        if (!cur.connected || cur.peers.isEmpty()) {
            emitToast("Nessun partecipante connesso nella stanza")
            return
        }
        val prov = playerStateProvider?.invoke()
        if (prov != null) {
            sendAction(
                "SEEK",
                JSONObject()
                    .put("time", prov.second.coerceAtLeast(0.0))
                    .put("playing", prov.first)
            )
            emitToast("Sincronizzazione manuale inviata a tutti!")
        } else {
            val targetPeer = cur.peers.values.firstOrNull { it.isHost } ?: cur.peers.values.first()
            _commands.tryEmit(
                JamCommand.RemoteSeek(
                    timeSec = targetPeer.currentTimeSec,
                    playing = targetPeer.isPlaying,
                    fromNick = targetPeer.nickname
                )
            )
            emitToast("Sincronizzato su ${targetPeer.nickname}")
        }
    }

    private fun checkPartyAllReady() {
        val party = _state.value.activeParty ?: return
        if (!party.isInitiator) return
        if (JamProtocolSupport.areAllAcceptedPeersReady(party.participants, party.localReady)) {
            startNow()
        } else if (party.participants.isNotEmpty() && party.participants.values.all { it == JamParticipantStatus.DECLINED }) {
            _state.value = _state.value.copy(
                activeParty = party.copy(
                    statusDetail = "Tutti i partecipanti hanno rifiutato. Puoi avviare da solo o annullare."
                )
            )
        }
    }

    private fun runCountdown(seconds: Int, proposalId: String, targetTimeSec: Double) {
        countdownJob?.cancel()
        countdownJob = scope.launch {
            val start = seconds.coerceIn(1, 5)
            for (n in start downTo 1) {
                if (_state.value.activeParty?.proposalId != proposalId && _state.value.countdownValue == null && n != start) {
                    return@launch
                }
                _state.value = _state.value.copy(countdownValue = n.toString())
                delay(1_000L)
            }
            _state.value = _state.value.copy(
                countdownValue = "VIA!",
                activeParty = null
            )
            _commands.tryEmit(JamCommand.PartyStartPlayback(proposalId, targetTimeSec))
            delay(850L)
            _state.value = _state.value.copy(countdownValue = null)
        }
    }

    private fun sendAction(type: String, data: JSONObject) {
        val cur = _state.value
        val ws = socket ?: return
        if (cur.roomCode.isBlank()) return
        val payload = JSONObject()
            .put("type", type)
            .put("clientId", clientId)
            .put("nickname", cur.nickname)
            .put("roomCode", cur.roomCode)
            .put("sentAt", System.currentTimeMillis())
        val keys = data.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            payload.put(k, data.get(k))
        }
        try {
            ws.send(MqttWebSocketCodec.encodePublish("filmviewer/jam/v1/${cur.roomCode}", payload.toString()))
        } catch (_: Exception) {}
    }

    private fun handleIncomingJson(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val senderId = obj.optString("clientId")
        if (senderId.isBlank() || senderId == clientId) return
        val cur = _state.value
        if (obj.optString("roomCode").let { it.isNotBlank() && it != cur.roomCode }) return

        val type = obj.optString("type")
        val nick = obj.optString("nickname", "Partecipante").ifBlank { "Partecipante" }
        val now = System.currentTimeMillis()

        when (type) {
            "JOIN" -> {
                val updatedPeers = cur.peers.toMutableMap()
                updatedPeers[senderId] = JamPeer(
                    clientId = senderId,
                    nickname = nick,
                    isHost = obj.optBoolean("isHost", false),
                    lastSeenMs = now
                )
                _state.value = cur.copy(peers = updatedPeers)

                val prov = playerStateProvider?.invoke()
                val welcome = JSONObject()
                    .put("isHost", cur.isHost)
                    .put("playing", prov?.first ?: false)
                    .put("currentTime", prov?.second ?: 0.0)
                cur.remoteMedia?.let { m ->
                    welcome.put(
                        "media",
                        JSONObject()
                            .put("title", m.title)
                            .put("mediaType", m.mediaType)
                            .put("id", m.id)
                            .put("slug", m.slug)
                            .put("season", m.season)
                            .put("episode", m.episode)
                    )
                }
                sendAction("WELCOME", welcome)
                emitToast("$nick si è unito alla JAM")
            }

            "WELCOME" -> {
                val updatedPeers = cur.peers.toMutableMap()
                val playing = obj.optBoolean("playing", false)
                val time = obj.optDouble("currentTime", 0.0)
                val existing = updatedPeers[senderId]
                updatedPeers[senderId] = JamPeer(
                    clientId = senderId,
                    nickname = nick,
                    isHost = obj.optBoolean("isHost", false),
                    isPlaying = playing,
                    currentTimeSec = time,
                    latencyMs = existing?.latencyMs,
                    lastSeenMs = now
                )
                val mediaObj = obj.optJSONObject("media")
                val welcomeMedia = if (mediaObj != null) {
                    val mTitle = mediaObj.optString("title")
                    if (mTitle.isNotBlank()) {
                        JamRemoteMedia(
                            title = mTitle,
                            mediaType = mediaObj.optString("mediaType", "movie"),
                            id = mediaObj.optLong("id", 0L),
                            slug = mediaObj.optString("slug", ""),
                            season = mediaObj.optInt("season", 1),
                            episode = mediaObj.optInt("episode", 0)
                        )
                    } else cur.remoteMedia
                } else cur.remoteMedia

                _state.value = cur.copy(peers = updatedPeers, remoteMedia = welcomeMedia)
                if (!cur.isHost && !isInPartyOrCountdown() && playing) {
                    _commands.tryEmit(JamCommand.RemoteSeek(timeSec = time, playing = true, fromNick = nick))
                }
            }

            "LEAVE" -> {
                val updatedPeers = cur.peers.toMutableMap()
                updatedPeers.remove(senderId)
                _state.value = cur.copy(peers = updatedPeers)
                emitToast("$nick ha lasciato la stanza")
                handlePeerRemoved(senderId, nick)
            }

            "NICK_CHANGE" -> {
                val updatedPeers = cur.peers.toMutableMap()
                val existing = updatedPeers[senderId]
                if (existing != null) {
                    updatedPeers[senderId] = existing.copy(nickname = nick, lastSeenMs = now)
                    _state.value = cur.copy(peers = updatedPeers)
                }
            }

            "PING" -> {
                touchPeer(senderId, nick, now)
                val origT = obj.optDouble("t", 0.0)
                if (origT > 0.0) {
                    sendAction("PONG", JSONObject().put("origT", origT).put("targetId", senderId))
                }
            }

            "PONG" -> {
                val targetId = obj.optString("targetId")
                val origT = obj.optDouble("origT", 0.0)
                if ((targetId.isBlank() || targetId == clientId) && origT > 0.0) {
                    val rtt = (now - origT.toLong()).coerceIn(1L, 9_999L)
                    updatePeer(senderId, nick, now) { it.copy(latencyMs = rtt) }
                } else {
                    touchPeer(senderId, nick, now)
                }
            }

            "PLAY" -> {
                val time = obj.optDouble("time", 0.0)
                updatePeer(senderId, nick, now) { it.copy(isPlaying = true, currentTimeSec = time) }
                if (!isInPartyOrCountdown()) {
                    _commands.tryEmit(JamCommand.RemotePlayPause(playing = true, timeSec = time, fromNick = nick))
                    emitToast("$nick ha premuto Play")
                }
            }

            "PAUSE" -> {
                val time = obj.optDouble("time", 0.0)
                updatePeer(senderId, nick, now) { it.copy(isPlaying = false, currentTimeSec = time) }
                if (!isInPartyOrCountdown()) {
                    _commands.tryEmit(JamCommand.RemotePlayPause(playing = false, timeSec = time, fromNick = nick))
                    emitToast("$nick ha messo in Pausa")
                }
            }

            "SEEK" -> {
                val time = obj.optDouble("time", 0.0)
                val playing = if (obj.has("playing")) obj.optBoolean("playing") else null
                updatePeer(senderId, nick, now) {
                    it.copy(currentTimeSec = time, isPlaying = playing ?: it.isPlaying)
                }
                if (!isInPartyOrCountdown()) {
                    _commands.tryEmit(JamCommand.RemoteSeek(timeSec = time, playing = playing, fromNick = nick))
                    emitToast("$nick ha sincronizzato a ${formatShortTime(time)}")
                }
            }

            "TICK" -> {
                val time = obj.optDouble("time", 0.0)
                val remotePlaying = obj.optBoolean("playing", true)
                updatePeer(senderId, nick, now) {
                    it.copy(isPlaying = remotePlaying, currentTimeSec = time)
                }
                if (!isInPartyOrCountdown()) {
                    val localProv = playerStateProvider?.invoke()
                    if (localProv != null && JamProtocolSupport.shouldCorrectDrift(
                            remotePlaying = remotePlaying,
                            localPlaying = localProv.first,
                            remoteTimeSec = time,
                            localTimeSec = localProv.second,
                            driftThresholdSec = cur.driftThresholdSec,
                            nowMs = now,
                            lastDriftFixMs = lastDriftFixMs
                        )
                    ) {
                        lastDriftFixMs = now
                        _commands.tryEmit(JamCommand.RemoteSeek(timeSec = time, playing = null, fromNick = nick))
                    }
                }
            }

            "MEDIA_ANNOUNCE" -> {
                touchPeer(senderId, nick, now)
                val mTitle = obj.optString("title")
                if (mTitle.isNotBlank()) {
                    val remote = JamRemoteMedia(
                        title = mTitle,
                        mediaType = obj.optString("mediaType", "movie"),
                        id = obj.optLong("id", 0L),
                        slug = obj.optString("slug", ""),
                        season = obj.optInt("season", 1),
                        episode = obj.optInt("episode", 0)
                    )
                    _state.value = _state.value.copy(remoteMedia = remote)
                    emitToast("$nick sta guardando $mTitle")
                }
            }

            "PARTY_PROPOSAL" -> {
                touchPeer(senderId, nick, now)
                val proposalId = obj.optString("proposalId")
                val media = JamProtocolSupport.parseProposalMedia(obj.optJSONObject("media"), activeDomain)
                if (proposalId.isNotBlank() && media != null) {
                    countdownJob?.cancel()
                    _state.value = _state.value.copy(
                        countdownValue = null,
                        activeParty = null,
                        incomingProposal = JamIncomingProposal(
                            proposalId = proposalId,
                            fromClientId = senderId,
                            fromNickname = nick,
                            roomCode = cur.roomCode,
                            media = media
                        ),
                        remoteMedia = JamRemoteMedia(
                            title = media.title,
                            mediaType = media.type,
                            id = media.id,
                            slug = media.slug,
                            season = media.season,
                            episode = media.episodeNumber
                        )
                    )
                    emitToast("$nick ti invita a guardare ${media.title}")
                }
            }

            "PARTY_RESPONSE" -> {
                touchPeer(senderId, nick, now)
                val proposalId = obj.optString("proposalId")
                val accepted = obj.optBoolean("accepted", false)
                val party = _state.value.activeParty
                if (party != null && party.proposalId == proposalId) {
                    val updatedMap = party.participants.toMutableMap()
                    if (accepted) {
                        if (updatedMap[senderId] != JamParticipantStatus.READY) {
                            updatedMap[senderId] = JamParticipantStatus.LOADING
                        }
                        emitToast("$nick ha accettato il Watch Party")
                    } else {
                        updatedMap[senderId] = JamParticipantStatus.DECLINED
                        emitToast("$nick ha rifiutato il Watch Party")
                    }
                    _state.value = _state.value.copy(
                        activeParty = party.copy(participants = updatedMap)
                    )
                    if (party.isInitiator) checkPartyAllReady()
                }
            }

            "PARTY_READY" -> {
                touchPeer(senderId, nick, now)
                val proposalId = obj.optString("proposalId")
                val party = _state.value.activeParty
                if (party != null && party.proposalId == proposalId) {
                    val updatedMap = party.participants.toMutableMap()
                    updatedMap[senderId] = JamParticipantStatus.READY
                    _state.value = _state.value.copy(
                        activeParty = party.copy(participants = updatedMap)
                    )
                    emitToast("$nick è pronto al via!")
                    if (party.isInitiator) checkPartyAllReady()
                }
            }

            "PARTY_START" -> {
                touchPeer(senderId, nick, now)
                val proposalId = obj.optString("proposalId")
                val countdownSec = obj.optInt("countdownSec", 3)
                val party = _state.value.activeParty
                if (party != null && party.proposalId == proposalId && !party.isInitiator) {
                    runCountdown(
                        seconds = countdownSec,
                        proposalId = proposalId,
                        targetTimeSec = party.media.startTimeSec.toDouble()
                    )
                }
            }

            "PARTY_CANCEL" -> {
                touchPeer(senderId, nick, now)
                val proposalId = obj.optString("proposalId")
                val stateNow = _state.value
                val matchActive = stateNow.activeParty?.proposalId == proposalId
                val matchIncoming = stateNow.incomingProposal?.proposalId == proposalId
                if (matchActive || matchIncoming) {
                    countdownJob?.cancel()
                    _state.value = stateNow.copy(
                        activeParty = if (matchActive) null else stateNow.activeParty,
                        incomingProposal = if (matchIncoming) null else stateNow.incomingProposal,
                        countdownValue = null
                    )
                    _commands.tryEmit(JamCommand.PartyCancelled(proposalId, "$nick ha annullato il Watch Party"))
                    emitToast("$nick ha annullato il Watch Party")
                }
            }
        }
    }

    private fun handlePeerRemoved(peerId: String, nick: String) {
        val stateNow = _state.value
        val incoming = stateNow.incomingProposal
        if (incoming != null && incoming.fromClientId == peerId) {
            _state.value = stateNow.copy(incomingProposal = null)
            _commands.tryEmit(JamCommand.PartyCancelled(incoming.proposalId, "$nick ha lasciato la JAM"))
            return
        }
        val party = _state.value.activeParty ?: return
        if (!party.isInitiator && party.initiatorId == peerId) {
            countdownJob?.cancel()
            _state.value = _state.value.copy(activeParty = null, countdownValue = null)
            _commands.tryEmit(JamCommand.PartyCancelled(party.proposalId, "$nick ha lasciato il Watch Party"))
        } else if (party.isInitiator && party.participants.containsKey(peerId)) {
            val updatedMap = party.participants.toMutableMap()
            updatedMap.remove(peerId)
            val detail = if (updatedMap.isEmpty()) {
                "Nessun altro partecipante rimasto. Puoi avviare da solo o annullare."
            } else party.statusDetail
            _state.value = _state.value.copy(
                activeParty = party.copy(participants = updatedMap, statusDetail = detail)
            )
            checkPartyAllReady()
        }
    }

    private fun touchPeer(senderId: String, nick: String, now: Long) {
        updatePeer(senderId, nick, now) { it }
    }

    private fun updatePeer(
        senderId: String,
        nick: String,
        now: Long,
        transform: (JamPeer) -> JamPeer
    ) {
        val cur = _state.value
        val updated = cur.peers.toMutableMap()
        val base = updated[senderId] ?: JamPeer(clientId = senderId, nickname = nick, isHost = false)
        updated[senderId] = transform(base.copy(nickname = nick, lastSeenMs = now))
        _state.value = cur.copy(peers = updated)
    }

    private fun emitToast(msg: String) {
        if (_state.value.showToasts) {
            _commands.tryEmit(JamCommand.Toast(msg))
        }
    }

    private fun formatShortTime(sec: Double): String {
        val total = sec.toLong().coerceAtLeast(0L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun leaveRoom(notify: Boolean = true) {
        intentionalDisconnect = true
        connectGen++
        connectTimeoutJob?.cancel()
        reconnectJob?.cancel()
        loopJob?.cancel()
        countdownJob?.cancel()

        val cur = _state.value
        val ws = socket
        if (notify && cur.connected && ws != null) {
            try {
                // Cancel any active Watch Party cleanly so peers are never left stuck
                val party = cur.activeParty
                if (party != null) {
                    if (party.isInitiator) {
                        sendAction("PARTY_CANCEL", JSONObject().put("proposalId", party.proposalId))
                    } else {
                        sendAction("PARTY_RESPONSE", JSONObject().put("proposalId", party.proposalId).put("accepted", false))
                    }
                } else if (cur.incomingProposal != null) {
                    sendAction(
                        "PARTY_RESPONSE",
                        JSONObject().put("proposalId", cur.incomingProposal.proposalId).put("accepted", false)
                    )
                }
                sendAction("LEAVE", JSONObject().put("nickname", cur.nickname))
                ws.send(MqttWebSocketCodec.encodeDisconnect())
            } catch (_: Exception) {}
        }
        try {
            ws?.close(1000, "leave")
        } catch (_: Exception) {}
        socket = null
        hasSubscribedOnce = false

        _state.value = JamUiState(
            nickname = cur.nickname,
            driftThresholdSec = cur.driftThresholdSec,
            showToasts = cur.showToasts
        )
    }
}
