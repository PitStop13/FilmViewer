package com.filmviewer.standalone.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.R
import com.filmviewer.standalone.data.db.AppDatabase
import com.filmviewer.standalone.data.model.Profile
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmTextField
import com.filmviewer.standalone.ui.common.parseHexColor
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSelectorScreen(
    profiles: List<Profile>,
    onSelectProfile: (Profile) -> Unit,
    onCreateProfile: (name: String, color: String, parentalControl: Boolean, callback: (Boolean, String?) -> Unit) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val tileSize = when {
        metrics.isTv -> 98.dp
        metrics.screenWidthDp < 380 -> 96.dp
        else -> 112.dp
    }
    val initialTileFocus = remember { FocusRequester() }

    var showCreateDialog by remember { mutableStateOf(profiles.isEmpty()) }
    var newName by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(AppDatabase.AVATAR_COLORS.first()) }
    var parentalControl by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(metrics.isTv, showCreateDialog, profiles.size) {
        if (metrics.isTv && !showCreateDialog) {
            runCatching { initialTileFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(pal.bgBase, pal.bgSurface, pal.bgBase)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(if (metrics.isTv) 28.dp else 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 8.dp else 10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_brand_icon),
                    contentDescription = "FilmViewer",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(if (metrics.isTv) 26.dp else 32.dp)
                )
                Text(
                    text = "FILMVIEWER",
                    color = pal.accent,
                    fontSize = if (metrics.isTv) 14.sp else 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (profiles.isEmpty()) "Crea il primo profilo" else "Chi sta guardando?",
                color = pal.text,
                fontSize = if (metrics.isTv) 24.sp else 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (profiles.isEmpty()) {
                    "Il primo profilo viene configurato automaticamente come Admin (nessuna password richiesta)"
                } else {
                    "Scegli un profilo per accedere al tuo catalogo, preferiti e cronologia"
                },
                color = pal.text2,
                fontSize = metrics.bodySize,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(if (metrics.isTv) 22.dp else 34.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 18.dp else 18.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 16.dp else 24.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            ) {
                profiles.forEachIndexed { idx, profile ->
                    ProfileSquareTile(
                        profile = profile,
                        size = tileSize,
                        modifier = if (idx == 0) Modifier.focusRequester(initialTileFocus) else Modifier,
                        onClick = { onSelectProfile(profile) }
                    )
                }

                // Add profile "+" tile
                AddProfileTile(
                    size = tileSize,
                    modifier = if (profiles.isEmpty()) Modifier.focusRequester(initialTileFocus) else Modifier,
                    onClick = {
                        newName = ""
                        selectedColor = AppDatabase.AVATAR_COLORS[profiles.size % AppDatabase.AVATAR_COLORS.size]
                        parentalControl = false
                        createError = null
                        showCreateDialog = true
                    }
                )
            }
        }

        if (showCreateDialog) {
            val isFirst = profiles.isEmpty()
            AlertDialog(
                onDismissRequest = { if (!isFirst) showCreateDialog = false },
                containerColor = pal.bgSurface,
                titleContentColor = pal.text,
                textContentColor = pal.text2,
                title = {
                    Text(
                        text = if (isFirst) "Crea Profilo Amministratore" else "Nuovo Profilo",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = if (isFirst) {
                                "Questo sarà il profilo principale con accesso alle Impostazioni. Potrai gestire altri profili in seguito."
                            } else {
                                "I nuovi profili partono come utenti Base. Un Admin può promuovere o modificare i profili nelle Impostazioni."
                            },
                            fontSize = 13.sp,
                            color = pal.text2
                        )
                        FilmTextField(
                            value = newName,
                            onValueChange = { newName = it; createError = null },
                            label = "Nome profilo (es. Mario, Bambini...)",
                            imeAction = ImeAction.Done,
                            onImeAction = {
                                onCreateProfile(newName, selectedColor, parentalControl) { ok, msg ->
                                    if (ok) showCreateDialog = false else createError = msg
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Colore Avatar", fontSize = 13.sp, color = pal.text, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppDatabase.AVATAR_COLORS.forEach { hex ->
                                val c = parseHexColor(hex)
                                val selected = selectedColor == hex
                                val swatchInt = remember { MutableInteractionSource() }
                                val swatchFocused by swatchInt.collectIsFocusedAsState()
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                        .border(
                                            width = if (selected || swatchFocused) 3.dp else 1.dp,
                                            color = if (swatchFocused || selected) Color.White else pal.border,
                                            shape = CircleShape
                                        )
                                        .clickable(interactionSource = swatchInt, indication = null) { selectedColor = hex }
                                )
                            }
                        }
                        if (!isFirst) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { parentalControl = !parentalControl }
                            ) {
                                Checkbox(checked = parentalControl, onCheckedChange = { parentalControl = it })
                                Spacer(Modifier.width(6.dp))
                                Text("Profilo Bambini / Filtro famiglie", fontSize = 13.sp, color = pal.text)
                            }
                        }
                        if (!createError.isNullOrBlank()) {
                            Text(createError!!, color = pal.danger, fontSize = 13.sp)
                        }
                    }
                },
                confirmButton = {
                    FilmActionButton(
                        label = "Crea",
                        onClick = {
                            onCreateProfile(newName, selectedColor, parentalControl) { ok, msg ->
                                if (ok) showCreateDialog = false else createError = msg
                            }
                        }
                    )
                },
                dismissButton = {
                    if (!isFirst) {
                        TextButton(onClick = { showCreateDialog = false }) {
                            Text("Annulla", color = pal.text2)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun ProfileSquareTile(
    profile: Profile,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "profScale")
    val avatarBg = parseHexColor(profile.avatarColor, pal.accent)
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(size)
            .scale(scale)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(avatarBg, avatarBg.copy(alpha = 0.65f))
                    )
                )
                .border(
                    width = if (focused) 4.dp else 1.5.dp,
                    color = if (focused) focusRingColor else pal.borderBright,
                    shape = RoundedCornerShape(18.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = profile.name.take(2).uppercase(),
                color = Color.White,
                fontSize = 38.sp,
                fontWeight = FontWeight.ExtraBold
            )

            if (profile.isAdmin) {
                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = "Admin",
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("ADMIN", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (profile.parentalControl) {
                Surface(
                    color = Color(0xFF10B981).copy(alpha = 0.9f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        "KIDS",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = profile.name,
            color = if (focused) pal.text else pal.text2,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AddProfileTile(
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "addProfScale")

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(size)
            .scale(scale)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(18.dp))
                .background(if (focused) pal.bgHover else pal.bgSurface)
                .border(
                    width = if (focused) 4.dp else 1.5.dp,
                    color = if (focused) pal.accentHover else pal.borderBright,
                    shape = RoundedCornerShape(18.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = "Aggiungi profilo",
                tint = if (focused) (if (pal.isLight) pal.accent else Color.White) else pal.text2,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Aggiungi profilo",
            color = if (focused) pal.text else pal.text2,
            fontSize = 14.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
