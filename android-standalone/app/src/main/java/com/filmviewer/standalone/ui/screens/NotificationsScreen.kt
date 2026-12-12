package com.filmviewer.standalone.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotificationsScreen(
    state: MainUiState,
    onOpenDetail: (Long, String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val isTv = metrics.isTv
    val dateFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.ITALIAN) }

    LazyColumn(
        contentPadding = PaddingValues(
            horizontal = metrics.sidePadding,
            vertical = if (isTv) 14.dp else 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 11.dp else 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                "Serie Seguite & Notifiche",
                color = pal.text,
                fontSize = metrics.sectionTitleSize,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.followedSeries.isNotEmpty()) {
            item {
                Text("Serie monitorate per nuovi episodi (${state.followedSeries.size})", color = pal.text2, fontSize = if (isTv) 10.5.sp else 14.sp, fontWeight = FontWeight.SemiBold)
            }
            items(state.followedSeries, key = { it.titleId }) { sw ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Surface(
                    color = if (focused) pal.bgHover else pal.bgSurface,
                    shape = RoundedCornerShape(if (isTv) 9.dp else 12.dp),
                    border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) pal.accentHover else pal.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (isTv) 9.dp else 12.dp))
                        .clickable(interactionSource = interaction, indication = null) {
                            onOpenDetail(sw.titleId, sw.slug)
                        }
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(if (isTv) 10.dp else 14.dp).fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(sw.name, color = pal.text, fontWeight = FontWeight.Bold, fontSize = if (isTv) 11.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Ultimo rilevato: S%02dE%02d".format(sw.lastSeason, sw.lastEpisode),
                                color = pal.text2,
                                fontSize = if (isTv) 9.sp else 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text("Apri →", color = pal.accentHover, fontSize = if (isTv) 10.sp else 13.sp, fontWeight = FontWeight.SemiBold, softWrap = false)
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text("Avvisi Recenti", color = pal.text2, fontSize = if (isTv) 10.5.sp else 14.sp, fontWeight = FontWeight.SemiBold)
        }

        if (state.notifications.isEmpty()) {
            item {
                Text(
                    "Nessuna notifica ancora. Segui una Serie TV dalla sua scheda per ricevere avvisi automatici quando escono nuovi episodi.",
                    color = pal.textMuted,
                    fontSize = if (isTv) 10.sp else 13.sp
                )
            }
        } else {
            items(state.notifications, key = { it.id }) { n ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Surface(
                    color = if (focused) pal.bgHover else pal.bgSurface,
                    shape = RoundedCornerShape(if (isTv) 9.dp else 12.dp),
                    border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) pal.accentHover else pal.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (isTv) 9.dp else 12.dp))
                        .clickable(interactionSource = interaction, indication = null) {
                            onOpenDetail(n.titleId, n.slug)
                        }
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(if (isTv) 10.dp else 14.dp).fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(n.titleName, color = pal.text, fontWeight = FontWeight.Bold, fontSize = if (isTv) 11.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(n.message, color = pal.green, fontSize = if (isTv) 9.5.sp else 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(dateFmt.format(Date(n.createdAt)), color = pal.textMuted, fontSize = if (isTv) 8.5.sp else 11.sp, softWrap = false)
                    }
                }
            }
        }
    }
}
