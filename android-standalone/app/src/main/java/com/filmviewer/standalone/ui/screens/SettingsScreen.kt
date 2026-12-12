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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.BuildConfig
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmFilterChip
import com.filmviewer.standalone.ui.common.FilmTextField
import com.filmviewer.standalone.ui.common.parseHexColor
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.ALL_THEMES
import com.filmviewer.standalone.ui.theme.FilmThemePalette
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onSetManualDomain: (String) -> Unit,
    onRediscoverDomain: () -> Unit,
    onToggleAutoRecovery: (Boolean) -> Unit,
    onToggleAdmin: (profileId: Long, makeAdmin: Boolean) -> Unit,
    onDeleteProfile: (profileId: Long) -> Unit,
    onCreateProfile: (name: String, color: String?, parental: Boolean, (Boolean, String?) -> Unit) -> Unit,
    onSelectTheme: (String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val active = state.activeProfile

    if (active == null || !active.isAdmin) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Accesso riservato ai profili Admin.", color = pal.danger, fontSize = 16.sp)
        }
        return
    }

    val isCompact = metrics.isCompactWidth
    val isTv = metrics.isTv
    val cardPad = if (isCompact || isTv) 12.dp else 18.dp
    val titleFs = if (isTv) 12.sp else 16.sp
    val bodyFs = if (isTv) 10.sp else 13.sp
    val subFs = if (isTv) 9.sp else 12.sp
    var activeTab by remember { mutableIntStateOf(0) } // 0=Dominio, 1=Profili, 2=Temi
    var domainInput by remember(state.domain) { mutableStateOf(state.domain) }
    var newProfileName by remember { mutableStateOf("") }
    var newProfileStatus by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(
            horizontal = metrics.sidePadding,
            vertical = if (isTv) 14.dp else 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 11.dp else 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 10.dp)) {
                Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = pal.accent, modifier = Modifier.size(if (isTv) 19.dp else 26.dp))
                Column {
                    Text("Impostazioni Admin", color = pal.text, fontSize = metrics.sectionTitleSize, fontWeight = FontWeight.Bold)
                    Text(
                        "StreamingCommunity standalone v${BuildConfig.VERSION_NAME} · Modalità Solo Streaming",
                        color = pal.text2,
                        fontSize = subFs
                    )
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilmFilterChip("Dominio Streaming", activeTab == 0) { activeTab = 0 }
                FilmFilterChip("Profili & Ruoli", activeTab == 1) { activeTab = 1 }
                FilmFilterChip("Temi Grafici", activeTab == 2) { activeTab = 2 }
            }
        }

        when (activeTab) {
            0 -> {
                item {
                    Surface(
                        color = pal.bgSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, pal.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 14.dp), modifier = Modifier.padding(cardPad)) {
                            Text("Dominio Sorgente & Auto-Recovery", color = pal.text, fontSize = titleFs, fontWeight = FontWeight.Bold)
                            Text(
                                "L'app trova automaticamente l'indirizzo attivo al primo avvio e quando il dominio corrente smette di rispondere.",
                                color = pal.text2,
                                fontSize = bodyFs
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text("Ripristino Automatico Dominio", color = pal.text, fontWeight = FontWeight.SemiBold, fontSize = if (isTv) 10.5.sp else 14.sp)
                                    Text("Controlla t.me/s/Streaming_community_sito e applica il dominio attivo", color = pal.textMuted, fontSize = subFs)
                                }
                                Switch(
                                    checked = state.autoRecoveryEnabled,
                                    onCheckedChange = onToggleAutoRecovery
                                )
                            }

                            FilmTextField(
                                value = domainInput,
                                onValueChange = { domainInput = it },
                                label = "Dominio attuale (es. streamingcommunityz.gg)",
                                imeAction = ImeAction.Done,
                                onImeAction = { onSetManualDomain(domainInput) },
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (state.domainStatusMessage.isNotBlank()) {
                                Text(state.domainStatusMessage, color = pal.accentHover, fontSize = 13.sp)
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilmActionButton(
                                    label = if (state.isDiscoveringDomain) "Verifica..." else "Verifica e Salva",
                                    icon = Icons.Default.Check,
                                    compact = isCompact,
                                    onClick = { onSetManualDomain(domainInput) }
                                )
                                FilmActionButton(
                                    label = if (isCompact) "Cerca Dominio" else "Cerca Dominio Automaticamente",
                                    icon = Icons.Default.Refresh,
                                    primary = false,
                                    compact = isCompact,
                                    onClick = onRediscoverDomain
                                )
                            }
                        }
                    }
                }
            }

            1 -> {
                item {
                    Surface(
                        color = pal.bgSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, pal.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 8.dp else 12.dp), modifier = Modifier.padding(cardPad)) {
                            Text("Gestione Profili (Senza Password)", color = pal.text, fontSize = titleFs, fontWeight = FontWeight.Bold)
                            Text(
                                "Solo gli Admin accedono alle Impostazioni. Puoi promuovere o revocare il ruolo Admin a qualunque profilo.",
                                color = pal.text2,
                                fontSize = bodyFs
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                FilmTextField(
                                    value = newProfileName,
                                    onValueChange = { newProfileName = it; newProfileStatus = null },
                                    label = "Nuovo profilo Base",
                                    imeAction = ImeAction.Done,
                                    onImeAction = {
                                        onCreateProfile(newProfileName, null, false) { ok, msg ->
                                            if (ok) newProfileName = ""
                                            newProfileStatus = msg
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                FilmActionButton(
                                    label = "Crea",
                                    compact = isCompact,
                                    onClick = {
                                        onCreateProfile(newProfileName, null, false) { ok, msg ->
                                            if (ok) newProfileName = ""
                                            newProfileStatus = msg
                                        }
                                    }
                                )
                            }
                            if (!newProfileStatus.isNullOrBlank()) {
                                Text(newProfileStatus!!, color = pal.accentHover, fontSize = 12.sp)
                            }
                        }
                    }
                }

                items(state.profiles.size, key = { state.profiles[it].id }) { idx ->
                    val p = state.profiles[idx]
                    val isCurrent = p.id == active.id
                    Surface(
                        color = pal.bgSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isCurrent) pal.accent else pal.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isCompact) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(14.dp).fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColor(p.avatarColor, pal.accent)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(p.name.take(2).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(p.name, color = pal.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (isCurrent) Text("(Attivo)", color = pal.accentHover, fontSize = 12.sp)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (p.isAdmin) {
                                                Icon(Icons.Default.Shield, contentDescription = null, tint = pal.yellow, modifier = Modifier.size(13.dp))
                                                Text("Amministratore", color = pal.yellow, fontSize = 12.sp)
                                            } else {
                                                Text(if (p.parentalControl) "Utente Base · Kids" else "Utente Base", color = pal.text2, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    FilmActionButton(
                                        label = if (p.isAdmin) "Rendi Base" else "Promuovi Admin",
                                        primary = false,
                                        compact = true,
                                        onClick = { onToggleAdmin(p.id, !p.isAdmin) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!isCurrent) {
                                        FilmActionButton(
                                            label = "",
                                            icon = Icons.Default.Delete,
                                            primary = false,
                                            compact = true,
                                            onClick = { onDeleteProfile(p.id) }
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(if (isTv) 10.dp else 14.dp).fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 9.dp else 12.dp),
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (isTv) 28.dp else 40.dp)
                                            .clip(CircleShape)
                                            .background(parseHexColor(p.avatarColor, pal.accent)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(p.name.take(2).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (isTv) 10.sp else 14.sp)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(p.name, color = pal.text, fontWeight = FontWeight.Bold, fontSize = if (isTv) 11.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (isCurrent) Text("(Attivo)", color = pal.accentHover, fontSize = subFs)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            if (p.isAdmin) {
                                                Icon(Icons.Default.Shield, contentDescription = null, tint = pal.yellow, modifier = Modifier.size(if (isTv) 10.dp else 13.dp))
                                                Text("Amministratore", color = pal.yellow, fontSize = subFs)
                                            } else {
                                                Text(if (p.parentalControl) "Utente Base · Kids" else "Utente Base", color = pal.text2, fontSize = subFs)
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilmActionButton(
                                        label = if (p.isAdmin) "Rendi Base" else "Promuovi Admin",
                                        primary = false,
                                        onClick = { onToggleAdmin(p.id, !p.isAdmin) }
                                    )
                                    if (!isCurrent) {
                                        FilmActionButton(
                                            label = "",
                                            icon = Icons.Default.Delete,
                                            primary = false,
                                            onClick = { onDeleteProfile(p.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                val themeCols = when {
                    metrics.isTv && metrics.screenWidthDp >= 1100 -> 4
                    metrics.isTv || metrics.screenWidthDp >= 600 -> 3
                    else -> 2
                }
                val rows = ALL_THEMES.chunked(themeCols)
                item {
                    Text(
                        "Scegli il Tema Grafico (${ALL_THEMES.size} temi inclusi)",
                        color = pal.text,
                        fontSize = titleFs,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowThemes ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 9.dp else 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowThemes.forEach { t ->
                            ThemePreviewCard(
                                palette = t,
                                selected = active.theme == t.id,
                                isTv = isTv,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelectTheme(t.id) }
                            )
                        }
                        repeat(themeCols - rowThemes.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    palette: FilmThemePalette,
    selected: Boolean,
    isTv: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val curPal = LocalFilmPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRingColor = if (curPal.isLight || palette.isLight) Color(0xFF0F172A) else Color.White
    val corner = if (isTv) 10.dp else 14.dp

    Surface(
        color = palette.bgSurface,
        shape = RoundedCornerShape(corner),
        border = BorderStroke(
            width = if (focused || selected) (if (isTv) 2.2.dp else 3.dp) else 1.dp,
            color = when {
                focused -> focusRingColor
                selected -> palette.accent
                else -> curPal.borderBright
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(if (isTv) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(if (isTv) 5.dp else 8.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(if (isTv) 13.dp else 18.dp).clip(CircleShape).background(palette.bgBase).border(1.dp, palette.borderBright, CircleShape))
                    Box(Modifier.size(if (isTv) 13.dp else 18.dp).clip(CircleShape).background(palette.accent))
                }
                Surface(color = palette.accent.copy(alpha = 0.22f), shape = RoundedCornerShape(if (isTv) 4.dp else 6.dp)) {
                    Text(palette.tag, color = palette.accentHover, fontSize = if (isTv) 8.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                }
            }
            Text(palette.name, color = palette.text, fontWeight = FontWeight.Bold, fontSize = if (isTv) 10.5.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(palette.description, color = palette.text2, fontSize = if (isTv) 8.5.sp else 11.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
