package com.filmviewer.standalone.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.common.PosterCard
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette

@Composable
fun FavoritesScreen(
    state: MainUiState,
    onOpenDetail: (Long, String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = metrics.sidePadding,
                vertical = if (metrics.isTv) 14.dp else 14.dp
            )
    ) {
        Text(
            text = "I Preferiti di ${state.activeProfile?.name.orEmpty()}",
            color = pal.text,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(if (metrics.isTv) 10.dp else 14.dp))

        if (state.favorites.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Non hai ancora aggiunto nessun film o serie ai Preferiti.",
                    color = pal.text2,
                    fontSize = if (metrics.isTv) 11.sp else 15.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (metrics.isTv) 108.dp else 132.dp),
                horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 12.dp else 18.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(state.favorites, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        width = metrics.cardWidth,
                        height = metrics.cardHeight,
                        fillCellWidth = true,
                        onClick = { onOpenDetail(item.id, item.slug) }
                    )
                }
            }
        }
    }
}
