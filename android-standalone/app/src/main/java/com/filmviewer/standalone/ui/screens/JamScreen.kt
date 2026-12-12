package com.filmviewer.standalone.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.data.jam.JamManager
import com.filmviewer.standalone.data.jam.JamPeer
import com.filmviewer.standalone.data.jam.JamUiState
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmFilterChip
import com.filmviewer.standalone.ui.common.FilmTextField
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@Composable
fun JamScreen(
    defaultNickname: String,
    onOpenRemoteMedia: (Long, String) -> Unit,
    onShowToast: (String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val clipboard = LocalClipboardManager.current
    val jam by JamManager.state.collectAsState()

    var nicknameInput by remember(jam.nickname) {
        mutableStateOf(jam.nickname.ifBlank { defaultNickname })
    }
    var joinCodeInput by remember { mutableStateOf("") }

    LaunchedEffect(defaultNickname) {
        if (jam.nickname == "Ospite" && defaultNickname.isNotBlank() && defaultNickname != "Ospite") {
            JamManager.setNickname(defaultNickname)
        }
    }

    val isWide = metrics.isTv || metrics.screenWidthDp >= 640

    LazyColumn(
        contentPadding = PaddingValues(
            horizontal = metrics.sidePadding,
            vertical = if (metrics.isTv) 14.dp else 18.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 12.dp else 16.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(pal.bgBase)
    ) {
        // ── Hero Header ──────────────────────────────────────────────────────────
        item(key = "jam_header") {
            JamHeaderBanner(
                jam = jam,
                isTv = metrics.isTv
            )
        }

        // ── Error Banner ─────────────────────────────────────────────────────────
        if (!jam.errorMessage.isNullOrBlank()) {
            item(key = "jam_error") {
                Surface(
                    color = pal.danger.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, pal.danger.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = jam.errorMessage.orEmpty(),
                        color = pal.danger,
                        fontSize = if (metrics.isTv) 10.5.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // ── Disconnected vs Connected Body ───────────────────────────────────────
        if (!jam.connected && !jam.connecting && !jam.reconnecting) {
            item(key = "jam_nickname_bar") {
                JamNicknameCard(
                    nicknameInput = nicknameInput,
                    onNicknameChange = { nicknameInput = it },
                    onSaveNickname = {
                        JamManager.setNickname(nicknameInput)
                        onShowToast("Nickname aggiornato: ${nicknameInput.trim().ifBlank { "Ospite" }}")
                    },
                    isTv = metrics.isTv
                )
            }

            item(key = "jam_lobby_cards") {
                if (isWide) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        JamCreateRoomCard(
                            isTv = metrics.isTv,
                            onCreate = { JamManager.createRoom(nicknameInput) },
                            modifier = Modifier.weight(1f)
                        )
                        JamJoinRoomCard(
                            codeInput = joinCodeInput,
                            onCodeChange = { joinCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                            onJoin = { JamManager.joinRoom(joinCodeInput, isHost = false, nickname = nicknameInput) },
                            isTv = metrics.isTv,
                            modifier = Modifier.weight(1.15f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        JamCreateRoomCard(
                            isTv = false,
                            onCreate = { JamManager.createRoom(nicknameInput) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        JamJoinRoomCard(
                            codeInput = joinCodeInput,
                            onCodeChange = { joinCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                            onJoin = { JamManager.joinRoom(joinCodeInput, isHost = false, nickname = nicknameInput) },
                            isTv = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item(key = "jam_how_it_works") {
                JamHowItWorksStrip(isWide = isWide, isTv = metrics.isTv)
            }
        } else {
            // Active Room Hero Card
            item(key = "jam_room_hero") {
                JamConnectedHeroCard(
                    jam = jam,
                    isTv = metrics.isTv,
                    isWide = isWide,
                    onCopyCode = {
                        clipboard.setText(AnnotatedString(jam.roomCode))
                        onShowToast("Codice ${jam.formattedRoomCode} copiato")
                    },
                    onForceSync = { JamManager.forceSync() },
                    onLeave = { JamManager.leaveRoom(notify = true) }
                )
            }

            // Room Dashboard (Participants + Controls & Media)
            item(key = "jam_dashboard") {
                if (isWide) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        JamParticipantsCard(
                            jam = jam,
                            isTv = metrics.isTv,
                            modifier = Modifier.weight(1.1f)
                        )
                        JamRoomSettingsAndMediaColumn(
                            jam = jam,
                            nicknameInput = nicknameInput,
                            onNicknameChange = { nicknameInput = it },
                            onSaveNickname = { JamManager.setNickname(nicknameInput) },
                            onSelectDrift = { JamManager.setDriftThreshold(it) },
                            onToggleToasts = { JamManager.setShowToasts(it) },
                            onOpenRemoteMedia = onOpenRemoteMedia,
                            isTv = metrics.isTv,
                            modifier = Modifier.weight(0.95f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        JamParticipantsCard(
                            jam = jam,
                            isTv = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                        JamRoomSettingsAndMediaColumn(
                            jam = jam,
                            nicknameInput = nicknameInput,
                            onNicknameChange = { nicknameInput = it },
                            onSaveNickname = { JamManager.setNickname(nicknameInput) },
                            onSelectDrift = { JamManager.setDriftThreshold(it) },
                            onToggleToasts = { JamManager.setShowToasts(it) },
                            onOpenRemoteMedia = onOpenRemoteMedia,
                            isTv = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JamHeaderBanner(jam: JamUiState, isTv: Boolean) {
    val pal = LocalFilmPalette.current
    val (dotColor, statusText) = when {
        jam.connected -> pal.green to "Connesso (${jam.brokerLabel.ifBlank { "JAM" }})"
        jam.connecting || jam.reconnecting -> pal.yellow to (jam.statusMessage.ifBlank { "Connessione..." })
        else -> pal.textMuted to "Non connesso"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 12.dp),
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (isTv) 34.dp else 44.dp)
                    .clip(RoundedCornerShape(if (isTv) 10.dp else 13.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(pal.accent, pal.accentHover.copy(alpha = 0.85f))
                        )
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.Group,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(if (isTv) 19.dp else 24.dp)
                )
            }
            Column {
                Text(
                    text = "JAM Watch Party",
                    color = pal.text,
                    fontSize = if (isTv) 16.sp else 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Visione sincronizzata tra Android TV, Smartphone e PC",
                    color = pal.text2,
                    fontSize = if (isTv) 10.sp else 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = if (isTv) 9.dp else 12.dp, vertical = if (isTv) 4.dp else 6.dp)
            ) {
                if (jam.connecting || jam.reconnecting) {
                    CircularProgressIndicator(color = dotColor, modifier = Modifier.size(11.dp), strokeWidth = 2.dp)
                } else {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                }
                Text(
                    text = statusText,
                    color = pal.text,
                    fontSize = if (isTv) 9.5.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    softWrap = false,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun JamNicknameCard(
    nicknameInput: String,
    onNicknameChange: (String) -> Unit,
    onSaveNickname: () -> Unit,
    isTv: Boolean
) {
    val pal = LocalFilmPalette.current
    val initials = nicknameInput.trim().take(2).uppercase().ifBlank { "OS" }

    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 12.dp else 16.dp),
        border = BorderStroke(1.dp, pal.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 12.dp),
            modifier = Modifier.padding(if (isTv) 11.dp else 15.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (isTv) 32.dp else 40.dp)
                    .clip(CircleShape)
                    .background(pal.accentMuted)
                    .border(1.dp, pal.accent.copy(alpha = 0.55f), CircleShape)
            ) {
                Text(initials, color = pal.accentHover, fontSize = if (isTv) 11.sp else 14.sp, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Il tuo nome nella stanza",
                    color = pal.text2,
                    fontSize = if (isTv) 9.5.sp else 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                FilmTextField(
                    value = nicknameInput,
                    onValueChange = onNicknameChange,
                    placeholder = "Es. Marco",
                    imeAction = ImeAction.Done,
                    onImeAction = onSaveNickname,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            FilmActionButton(
                label = "Salva",
                icon = Icons.Default.Check,
                primary = false,
                onClick = onSaveNickname
            )
        }
    }
}

@Composable
private fun JamCreateRoomCard(
    isTv: Boolean,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalFilmPalette.current
    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
        border = BorderStroke(1.dp, pal.accent.copy(alpha = 0.48f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = listOf(pal.accent.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
                .padding(if (isTv) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isTv) 28.dp else 34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(pal.accent.copy(alpha = 0.2f))
                ) {
                    Icon(Icons.Default.AddCircle, contentDescription = null, tint = pal.accentHover, modifier = Modifier.size(if (isTv) 16.dp else 20.dp))
                }
                Text(
                    text = "Crea una Stanza",
                    color = pal.text,
                    fontSize = if (isTv) 13.5.sp else 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Genera un codice stanza a 6 cifre e condividilo. Quando fai partire un titolo, la JAM chiederà agli amici di unirsi.",
                color = pal.text2,
                fontSize = if (isTv) 10.sp else 13.sp,
                lineHeight = if (isTv) 14.sp else 18.sp
            )
            Spacer(Modifier.height(if (isTv) 2.dp else 4.dp))
            FilmActionButton(
                label = "Crea Stanza JAM",
                icon = Icons.Default.Group,
                primary = true,
                onClick = onCreate,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun JamJoinRoomCard(
    codeInput: String,
    onCodeChange: (String) -> Unit,
    onJoin: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    val pal = LocalFilmPalette.current
    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
        border = BorderStroke(1.dp, pal.borderBright),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(if (isTv) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isTv) 28.dp else 34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(pal.bgRaised)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, tint = pal.green, modifier = Modifier.size(if (isTv) 16.dp else 20.dp))
                }
                Text(
                    text = "Partecipa ad una Stanza",
                    color = pal.text,
                    fontSize = if (isTv) 13.5.sp else 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Inserisci il codice a 6 cifre ricevuto da chi ospita la sessione (funziona anche con chi è sul browser PC).",
                color = pal.text2,
                fontSize = if (isTv) 10.sp else 13.sp,
                lineHeight = if (isTv) 14.sp else 18.sp
            )
            FilmTextField(
                value = codeInput,
                onValueChange = onCodeChange,
                placeholder = "Codice 6 cifre (es. 482910)",
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Go,
                onImeAction = onJoin,
                modifier = Modifier.fillMaxWidth()
            )
            FilmActionButton(
                label = "Entra nella Stanza",
                icon = Icons.AutoMirrored.Filled.Login,
                primary = false,
                onClick = onJoin,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun JamHowItWorksStrip(isWide: Boolean, isTv: Boolean) {
    val pal = LocalFilmPalette.current
    val steps = listOf(
        "1 · Stanza Condivisa" to "Crea o inserisci il codice #123 456 tra TV, telefono o browser web.",
        "2 · Proposta Watch Party" to "Quando avvii un film in JAM, gli amici ricevono l'invito prima che parta.",
        "3 · Avvio Sincronizzato" to "Tutti caricano in pausa: poi parte il countdown 3-2-1-VIA insieme!"
    )

    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 12.dp else 16.dp),
        border = BorderStroke(1.dp, pal.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (isWide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(if (isTv) 12.dp else 16.dp)
            ) {
                steps.forEach { (title, desc) ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(pal.bgRaised.copy(alpha = 0.65f))
                            .padding(if (isTv) 9.dp else 12.dp)
                    ) {
                        Text(title, color = pal.accentHover, fontSize = if (isTv) 10.sp else 13.sp, fontWeight = FontWeight.Bold)
                        Text(desc, color = pal.text2, fontSize = if (isTv) 9.5.sp else 12.sp, lineHeight = if (isTv) 13.sp else 16.sp)
                    }
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(14.dp)
            ) {
                steps.forEach { (title, desc) ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(pal.bgRaised.copy(alpha = 0.65f))
                            .padding(11.dp)
                    ) {
                        Text(title, color = pal.accentHover, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(desc, color = pal.text2, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun JamConnectedHeroCard(
    jam: JamUiState,
    isTv: Boolean,
    isWide: Boolean,
    onCopyCode: () -> Unit,
    onForceSync: () -> Unit,
    onLeave: () -> Unit
) {
    val pal = LocalFilmPalette.current
    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
        border = BorderStroke(1.5.dp, pal.green.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        val contentPadding = if (isTv) 14.dp else 18.dp
        val bodyContent: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (jam.isHost) pal.accentMuted else pal.green.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (jam.isHost) pal.accent.copy(alpha = 0.55f) else pal.green.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = if (jam.isHost) "HOST STANZA" else "PARTECIPANTE",
                            color = if (jam.isHost) pal.accentHover else pal.green,
                            fontSize = if (isTv) 9.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (jam.brokerLabel.isNotBlank()) {
                        Text(
                            text = "Server ${jam.brokerLabel}",
                            color = pal.textMuted,
                            fontSize = if (isTv) 9.5.sp else 11.5.sp
                        )
                    }
                }
                Text(
                    text = jam.formattedRoomCode.ifBlank { "#------" },
                    color = pal.text,
                    fontSize = if (isTv) 26.sp else 34.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
                Text(
                    text = jam.statusMessage.ifBlank { "Connesso in sincronizzazione" },
                    color = pal.text2,
                    fontSize = if (isTv) 10.sp else 12.5.sp
                )
            }
        }

        if (isWide) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(pal.green.copy(alpha = 0.10f), Color.Transparent)))
                    .padding(contentPadding)
            ) {
                Box(modifier = Modifier.weight(1f)) { bodyContent() }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilmActionButton(label = "Copia Codice", icon = Icons.Default.ContentCopy, primary = false, onClick = onCopyCode)
                    FilmActionButton(label = "Forza Sincro", icon = Icons.Default.Sync, primary = true, onClick = onForceSync)
                    FilmActionButton(label = "Esci dalla JAM", icon = Icons.AutoMirrored.Filled.ExitToApp, primary = false, onClick = onLeave)
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(pal.green.copy(alpha = 0.10f), Color.Transparent)))
                    .padding(contentPadding)
            ) {
                bodyContent()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilmActionButton(label = "Copia", icon = Icons.Default.ContentCopy, primary = false, onClick = onCopyCode, modifier = Modifier.weight(1f))
                    FilmActionButton(label = "Sincro", icon = Icons.Default.Sync, primary = true, onClick = onForceSync, modifier = Modifier.weight(1f))
                }
                FilmActionButton(
                    label = "Esci dalla Stanza JAM",
                    icon = Icons.AutoMirrored.Filled.ExitToApp,
                    primary = false,
                    onClick = onLeave,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun JamParticipantsCard(
    jam: JamUiState,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    val pal = LocalFilmPalette.current
    Surface(
        color = pal.bgSurface,
        shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
        border = BorderStroke(1.dp, pal.border),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(if (isTv) 13.dp else 17.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Partecipanti",
                    color = pal.text,
                    fontSize = if (isTv) 13.5.sp else 16.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Surface(color = pal.bgRaised, shape = RoundedCornerShape(50)) {
                    Text(
                        text = "${jam.peers.size + 1} attivi",
                        color = pal.green,
                        fontSize = if (isTv) 9.5.sp else 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            // Local user row
            PeerRowItem(
                nickname = jam.nickname,
                isSelf = true,
                isHost = jam.isHost,
                isPlaying = null,
                timeSec = 0.0,
                latencyMs = null,
                isTv = isTv
            )

            if (jam.peers.isEmpty()) {
                Surface(
                    color = pal.bgRaised.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, pal.border)
                ) {
                    Text(
                        text = "In attesa che i tuoi amici entrino con il codice ${jam.formattedRoomCode}.\nQuando avvii un film, partirà l'invito Watch Party sincronizzato!",
                        color = pal.text2,
                        fontSize = if (isTv) 9.5.sp else 12.sp,
                        lineHeight = if (isTv) 14.sp else 17.sp,
                        modifier = Modifier.padding(if (isTv) 10.dp else 13.dp)
                    )
                }
            } else {
                jam.peers.values.sortedByDescending { it.isHost }.forEach { peer: JamPeer ->
                    PeerRowItem(
                        nickname = peer.nickname,
                        isSelf = false,
                        isHost = peer.isHost,
                        isPlaying = peer.isPlaying,
                        timeSec = peer.currentTimeSec,
                        latencyMs = peer.latencyMs,
                        isTv = isTv
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerRowItem(
    nickname: String,
    isSelf: Boolean,
    isHost: Boolean,
    isPlaying: Boolean?,
    timeSec: Double,
    latencyMs: Long?,
    isTv: Boolean
) {
    val pal = LocalFilmPalette.current
    val initials = nickname.trim().take(2).uppercase().ifBlank { "?" }
    val pingColor = when {
        latencyMs == null -> pal.textMuted
        latencyMs < 110L -> pal.green
        latencyMs < 260L -> pal.yellow
        else -> pal.danger
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(if (isSelf) pal.accentMuted.copy(alpha = 0.45f) else pal.bgRaised)
            .padding(horizontal = if (isTv) 10.dp else 12.dp, vertical = if (isTv) 7.dp else 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (isTv) 26.dp else 32.dp)
                    .clip(CircleShape)
                    .background(if (isSelf) pal.accent else pal.bgHover)
            ) {
                Text(
                    text = initials,
                    color = Color.White,
                    fontSize = if (isTv) 9.5.sp else 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isSelf) "$nickname (Tu)" else nickname,
                        color = pal.text,
                        fontSize = if (isTv) 10.5.sp else 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isHost) {
                        Surface(color = pal.accent.copy(alpha = 0.22f), shape = RoundedCornerShape(50)) {
                            Text(
                                text = "Host",
                                color = pal.accentHover,
                                fontSize = if (isTv) 8.sp else 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                if (isPlaying != null) {
                    val tLong = timeSec.toLong().coerceAtLeast(0L)
                    val mm = (tLong % 3600L) / 60L
                    val ss = tLong % 60L
                    val hh = tLong / 3600L
                    val timeStr = if (hh > 0) "%d:%02d:%02d".format(hh, mm, ss) else "%02d:%02d".format(mm, ss)
                    Text(
                        text = if (isPlaying) "▶ In riproduzione · $timeStr" else "⏸ In pausa · $timeStr",
                        color = if (isPlaying) pal.green else pal.text2,
                        fontSize = if (isTv) 9.sp else 11.sp
                    )
                }
            }
        }

        if (latencyMs != null) {
            Surface(color = pingColor.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
                Text(
                    text = "${latencyMs} ms",
                    color = pingColor,
                    fontSize = if (isTv) 9.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JamRoomSettingsAndMediaColumn(
    jam: JamUiState,
    nicknameInput: String,
    onNicknameChange: (String) -> Unit,
    onSaveNickname: () -> Unit,
    onSelectDrift: (Double) -> Unit,
    onToggleToasts: (Boolean) -> Unit,
    onOpenRemoteMedia: (Long, String) -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    val pal = LocalFilmPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 12.dp), modifier = modifier) {
        // Shared media card (if any)
        jam.remoteMedia?.let { media ->
            Surface(
                color = pal.bgSurface,
                shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
                border = BorderStroke(1.dp, pal.accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(if (isTv) 13.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "In visione nella stanza",
                        color = pal.accentHover,
                        fontSize = if (isTv) 9.5.sp else 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = media.title,
                        color = pal.text,
                        fontSize = if (isTv) 13.sp else 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val epLabel = if (media.mediaType == "tv" && media.episode > 0) {
                        "Serie TV · S%02dE%02d".format(media.season.coerceAtLeast(1), media.episode)
                    } else if (media.mediaType == "tv") {
                        "Serie TV"
                    } else {
                        "Film"
                    }
                    Text(epLabel, color = pal.text2, fontSize = if (isTv) 10.sp else 12.5.sp)
                    if (media.id > 0L) {
                        FilmActionButton(
                            label = "Apri Scheda & Guarda",
                            icon = Icons.Default.PlayArrow,
                            primary = true,
                            onClick = { onOpenRemoteMedia(media.id, media.slug) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Sync preferences card
        Surface(
            color = pal.bgSurface,
            shape = RoundedCornerShape(if (isTv) 14.dp else 18.dp),
            border = BorderStroke(1.dp, pal.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(if (isTv) 13.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 9.dp else 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = pal.accentHover, modifier = Modifier.size(if (isTv) 15.dp else 18.dp))
                    Text(
                        text = "Preferenze Sincronizzazione",
                        color = pal.text,
                        fontSize = if (isTv) 12.5.sp else 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Tolleranza Anti-Drift", color = pal.text2, fontSize = if (isTv) 9.5.sp else 12.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            1.0 to "1.0s Preciso",
                            1.5 to "1.5s Bilanciato",
                            2.5 to "2.5s Rilassato"
                        ).forEach { (sec, label) ->
                            FilmFilterChip(
                                label = label,
                                selected = kotlin.math.abs(jam.driftThresholdSec - sec) < 0.05,
                                onClick = { onSelectDrift(sec) }
                            )
                        }
                    }
                }

                // Toasts toggle row (D-pad friendly)
                val toastInteraction = remember { MutableInteractionSource() }
                val toastFocused by toastInteraction.collectIsFocusedAsState()
                val ringColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(pal.bgRaised)
                        .border(
                            width = if (toastFocused) 2.dp else 1.dp,
                            color = if (toastFocused) ringColor else pal.border,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(interactionSource = toastInteraction, indication = null) {
                            onToggleToasts(!jam.showToasts)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Notifiche a schermo", color = pal.text, fontSize = if (isTv) 10.5.sp else 13.sp, fontWeight = FontWeight.Medium)
                        Text("Avvisi di Play, Pausa e ingressi nella JAM", color = pal.textMuted, fontSize = if (isTv) 9.sp else 11.sp)
                    }
                    Switch(
                        checked = jam.showToasts,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = pal.accent
                        )
                    )
                }

                // Quick inline nickname update while connected
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilmTextField(
                        value = nicknameInput,
                        onValueChange = onNicknameChange,
                        placeholder = "Cambia nickname",
                        imeAction = ImeAction.Done,
                        onImeAction = onSaveNickname,
                        modifier = Modifier.weight(1f)
                    )
                    FilmActionButton(
                        label = "Aggiorna",
                        primary = false,
                        onClick = onSaveNickname
                    )
                }
            }
        }
    }
}
