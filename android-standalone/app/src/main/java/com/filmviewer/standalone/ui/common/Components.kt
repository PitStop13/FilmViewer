package com.filmviewer.standalone.ui.common

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.filmviewer.standalone.data.model.ContinueItem
import com.filmviewer.standalone.data.model.TitleSummary
import com.filmviewer.standalone.data.network.FilmImageLoader
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

fun parseHexColor(hex: String, fallback: Color = Color(0xFF3D6BF5)): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

@Composable
fun FilmActionButton(
    label: String,
    icon: ImageVector? = null,
    primary: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val pal = LocalFilmPalette.current
    val isTv = rememberIsTv()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(110),
        label = "btnScale"
    )
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
    val hasLabel = label.isNotBlank()
    val useCompact = compact || isTv
    val hPad = when {
        !hasLabel -> if (isTv) 9.dp else 12.dp
        isTv -> 11.dp
        compact -> 12.dp
        else -> 16.dp
    }
    val vPad = when {
        isTv -> 5.dp
        compact -> 8.dp
        else -> 10.dp
    }
    val minH = if (isTv) 28.dp else 40.dp
    val minW = if (hasLabel) (if (isTv) 44.dp else 58.dp) else (if (isTv) 32.dp else 44.dp)
    val corner = if (isTv) 8.dp else 10.dp
    val iconSz = if (isTv) 13.5.dp else 18.dp
    val textSz = if (isTv) 10.sp else if (useCompact) 12.5.sp else 13.5.sp
    val focusBorderW = if (isTv) 2.dp else 2.5.dp

    if (primary) {
        Button(
            onClick = onClick,
            interactionSource = interaction,
            shape = RoundedCornerShape(corner),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (focused) pal.accentHover else pal.accent,
                contentColor = Color.White
            ),
            border = if (focused) BorderStroke(focusBorderW, focusRingColor) else null,
            contentPadding = PaddingValues(horizontal = hPad, vertical = vPad),
            modifier = modifier
                .defaultMinSize(minWidth = minW, minHeight = minH)
                .graphicsLayer { scaleX = scale; scaleY = scale }
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = if (hasLabel) null else "Azione", modifier = Modifier.size(iconSz))
                if (hasLabel) Spacer(Modifier.width(if (isTv) 5.dp else 7.dp))
            }
            if (hasLabel) {
                Text(
                    text = label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = textSz,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            interactionSource = interaction,
            shape = RoundedCornerShape(corner),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (focused) pal.bgHover else pal.bgRaised.copy(alpha = 0.85f),
                contentColor = pal.text
            ),
            border = BorderStroke(
                if (focused) focusBorderW else 1.dp,
                if (focused) (if (pal.isLight) focusRingColor else pal.accentHover) else pal.borderBright
            ),
            contentPadding = PaddingValues(horizontal = hPad, vertical = vPad),
            modifier = modifier
                .defaultMinSize(minWidth = minW, minHeight = minH)
                .graphicsLayer { scaleX = scale; scaleY = scale }
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = if (hasLabel) null else "Azione", modifier = Modifier.size(iconSz))
                if (hasLabel) Spacer(Modifier.width(if (isTv) 5.dp else 7.dp))
            }
            if (hasLabel) {
                Text(
                    text = label,
                    fontWeight = FontWeight.Medium,
                    fontSize = textSz,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun FilmFilterChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = LocalFilmPalette.current
    val isTv = rememberIsTv()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White
    val bg by animateColorAsState(
        when {
            selected -> pal.accent
            focused -> pal.bgHover
            else -> pal.bgSurface
        },
        label = "chipBg"
    )

    Surface(
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(
            width = if (focused) (if (isTv) 2.dp else 2.5.dp) else 1.dp,
            color = when {
                focused -> focusRingColor
                selected -> pal.accent
                else -> pal.borderBright
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else pal.text2,
            fontSize = if (isTv) 9.5.sp else 13.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(
                horizontal = if (isTv) 11.dp else 16.dp,
                vertical = if (isTv) 6.dp else 9.dp
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PosterCard(
    item: TitleSummary,
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillCellWidth: Boolean = false
) {
    val pal = LocalFilmPalette.current
    val isTv = rememberIsTv()
    val ctx = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(110),
        label = "cardScale"
    )
    val corner = if (isTv) 9.dp else 12.dp

    val containerMod = if (fillCellWidth) modifier.fillMaxWidth() else modifier.width(width)
    val posterBoxMod = if (fillCellWidth) {
        Modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
    } else {
        Modifier
            .width(width)
            .height(height)
    }

    Column(
        modifier = containerMod
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = posterBoxMod
                .clip(RoundedCornerShape(corner))
                .background(pal.bgSurface)
                .border(
                    width = if (focused) (if (isTv) 2.2.dp else 3.dp) else 1.dp,
                    color = if (focused) pal.accentHover else pal.border,
                    shape = RoundedCornerShape(corner)
                )
        ) {
            if (item.displayImage.isNotBlank()) {
                val posterReq = remember(item.displayImage) {
                    ImageRequest.Builder(ctx)
                        .data(item.displayImage)
                        .size(480, 720)
                        .scale(Scale.FIT)
                        .precision(Precision.INEXACT)
                        .build()
                }
                AsyncImage(
                    model = posterReq,
                    imageLoader = FilmImageLoader.get(ctx),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize().background(pal.bgRaised),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        item.name.take(2).uppercase(),
                        color = pal.textMuted,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (isTv) 17.sp else 24.sp
                    )
                }
            }

            // Bottom gradient for badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isTv) 36.dp else 52.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
            )

            // Type badge
            Surface(
                color = (if (item.isTv) pal.accent else Color(0xFF0EA5E9)).copy(alpha = 0.9f),
                shape = RoundedCornerShape(if (isTv) 4.dp else 6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(if (isTv) 5.dp else 7.dp)
            ) {
                Text(
                    text = if (item.isTv) "SERIE" else "FILM",
                    color = Color.White,
                    fontSize = if (isTv) 7.sp else 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = if (isTv) 4.dp else 6.dp, vertical = if (isTv) 1.5.dp else 2.dp)
                )
            }

            if (item.score.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(if (isTv) 4.dp else 6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (isTv) 5.dp else 7.dp)
                ) {
                    Text(
                        text = "★ ${item.score}",
                        color = pal.yellow,
                        fontSize = if (isTv) 7.5.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = if (isTv) 4.dp else 6.dp, vertical = if (isTv) 1.5.dp else 2.dp)
                    )
                }
            }

            if (item.year.isNotBlank() || item.quality.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = if (isTv) 5.dp else 8.dp, vertical = if (isTv) 4.dp else 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 4.dp else 6.dp)
                ) {
                    if (item.year.isNotBlank()) {
                        Text(item.year, color = Color.White.copy(alpha = 0.85f), fontSize = if (isTv) 7.5.sp else 10.sp)
                    }
                    if (item.quality.isNotBlank()) {
                        Text(
                            item.quality,
                            color = pal.accentHover,
                            fontSize = if (isTv) 7.5.sp else 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(if (isTv) 4.dp else 6.dp))
        Text(
            text = item.name,
            color = if (focused) pal.accentHover else pal.text,
            fontSize = if (isTv) 9.5.sp else 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
fun ContinueCard(
    item: ContinueItem,
    width: Dp,
    height: Dp,
    onResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalFilmPalette.current
    val isTv = rememberIsTv()
    val ctx = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(110),
        label = "cwScale"
    )
    val corner = if (isTv) 9.dp else 12.dp

    Column(
        modifier = modifier
            .width(width)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onResume)
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(height)
                .clip(RoundedCornerShape(corner))
                .background(pal.bgSurface)
                .border(
                    width = if (focused) (if (isTv) 2.2.dp else 3.dp) else 1.dp,
                    color = if (focused) pal.accentHover else pal.border,
                    shape = RoundedCornerShape(corner)
                )
        ) {
            if (item.posterUrl.isNotBlank()) {
                val cwReq = remember(item.posterUrl) {
                    ImageRequest.Builder(ctx)
                        .data(item.posterUrl)
                        .size(640, 360)
                        .scale(Scale.FIT)
                        .precision(Precision.INEXACT)
                        .build()
                }
                AsyncImage(
                    model = cwReq,
                    imageLoader = FilmImageLoader.get(ctx),
                    contentDescription = item.titleName,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
            )
            // Center play circle badge
            Box(
                modifier = Modifier
                    .size(if (isTv) 28.dp else 40.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(pal.accent.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Text("▶", color = Color.White, fontSize = if (isTv) 10.sp else 14.sp)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
            ) {
                val subtitle = if (item.mediaType == "tv" && item.season > 0) {
                    "S%02dE%02d".format(item.season, item.episode) +
                        if (item.episodeName.isNotBlank()) " · ${item.episodeName}" else ""
                } else {
                    val mins = (item.positionSec / 60).toInt()
                    "Riprendi da ${mins}m"
                }
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = if (isTv) 8.5.sp else 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = if (isTv) 6.dp else 8.dp, vertical = if (isTv) 3.dp else 4.dp)
                )
                LinearProgressIndicator(
                    progress = { item.progressRatio.coerceAtLeast(0.04f) },
                    color = pal.accent,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth().height(if (isTv) 3.dp else 4.dp)
                )
            }
        }
        Spacer(Modifier.height(if (isTv) 4.dp else 5.dp))
        Text(
            text = item.titleName,
            color = if (focused) pal.accentHover else pal.text,
            fontSize = if (isTv) 9.5.sp else 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * TV-safe text field:
 * - On mobile/tablet behaves as a standard OutlinedTextField.
 * - On TV, D-pad focus highlights the box WITHOUT opening the on-screen keyboard.
 *   Pressing OK/Click enters edit mode and opens the keyboard; closing the keyboard or
 *   submitting returns D-pad focus back onto the field box itself so navigation never jumps away.
 */
@Composable
fun FilmTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String = "",
    imeAction: ImeAction = ImeAction.Done,
    keyboardType: KeyboardType = KeyboardType.Text,
    onImeAction: () -> Unit = {},
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val pal = LocalFilmPalette.current
    val isTv = rememberIsTv()

    if (!isTv) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = if (label.isNotBlank()) ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            singleLine = true,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onDone = { onImeAction() },
                onSearch = { onImeAction() },
                onGo = { onImeAction() }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = pal.text,
                unfocusedTextColor = pal.text,
                focusedBorderColor = pal.accent,
                unfocusedBorderColor = pal.borderBright,
                focusedContainerColor = pal.bgInput,
                unfocusedContainerColor = pal.bgInput
            ),
            modifier = modifier
        )
        return
    }

    var isEditing by remember { mutableStateOf(false) }
    var returnFocusToNav by remember { mutableStateOf(false) }
    val navFocusRequester = remember { FocusRequester() }
    val editFocusRequester = remember { FocusRequester() }
    val navInteraction = remember { MutableInteractionSource() }
    val navFocused by navInteraction.collectIsFocusedAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    var wasImeShown by remember { mutableStateOf(false) }
    val focusRingColor = if (pal.isLight) Color(0xFF0F172A) else Color.White

    fun exitEditing(triggerAction: Boolean = false) {
        keyboard?.hide()
        wasImeShown = false
        returnFocusToNav = true
        isEditing = false
        if (triggerAction) onImeAction()
    }

    if (!isEditing) {
        LaunchedEffect(returnFocusToNav) {
            if (returnFocusToNav) {
                returnFocusToNav = false
                runCatching { navFocusRequester.requestFocus() }
            }
        }

        val displayHint = placeholder.ifBlank { label }
        Surface(
            color = if (navFocused) pal.bgHover else pal.bgInput,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                width = if (navFocused) 2.dp else 1.dp,
                color = if (navFocused) focusRingColor else pal.borderBright
            ),
            modifier = modifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .focusRequester(navFocusRequester)
                .clickable(interactionSource = navInteraction, indication = null) {
                    isEditing = true
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (leadingIcon != null) leadingIcon()
                Text(
                    text = value.ifBlank { displayHint },
                    color = if (value.isNotBlank()) pal.text else pal.textMuted,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (navFocused) {
                    Text(
                        text = "OK per scrivere",
                        color = pal.accentHover,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = false
                    )
                }
            }
        }
    } else {
        var hadEditFocus by remember { mutableStateOf(false) }

        BackHandler(enabled = true) {
            exitEditing(triggerAction = false)
        }

        LaunchedEffect(Unit) {
            wasImeShown = false
            hadEditFocus = false
            runCatching { editFocusRequester.requestFocus() }
            keyboard?.show()
        }

        LaunchedEffect(imeVisible) {
            if (imeVisible) {
                wasImeShown = true
            } else if (wasImeShown) {
                exitEditing(triggerAction = false)
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = if (label.isNotBlank()) ({ Text(label, fontSize = 10.sp, maxLines = 1) }) else null,
            placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder, fontSize = 11.sp, maxLines = 1) }) else null,
            textStyle = TextStyle(fontSize = 11.5.sp, color = pal.text),
            singleLine = true,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onDone = { exitEditing(triggerAction = true) },
                onSearch = { exitEditing(triggerAction = true) },
                onGo = { exitEditing(triggerAction = true) }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = pal.text,
                unfocusedTextColor = pal.text,
                focusedBorderColor = pal.accentHover,
                unfocusedBorderColor = pal.borderBright,
                focusedContainerColor = pal.bgInput,
                unfocusedContainerColor = pal.bgInput
            ),
            modifier = modifier
                .focusRequester(editFocusRequester)
                .onFocusChanged { fs ->
                    if (fs.isFocused) {
                        hadEditFocus = true
                    } else if (hadEditFocus) {
                        // User navigated away via D-pad while editing: leave edit mode without stealing focus
                        keyboard?.hide()
                        wasImeShown = false
                        isEditing = false
                    }
                }
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    if (native.action == KeyEvent.ACTION_DOWN &&
                        (native.keyCode == KeyEvent.KEYCODE_BACK || native.keyCode == KeyEvent.KEYCODE_ESCAPE)
                    ) {
                        exitEditing(triggerAction = false)
                        true
                    } else {
                        false
                    }
                }
        )
    }
}
