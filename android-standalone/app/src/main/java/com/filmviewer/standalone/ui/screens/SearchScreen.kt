package com.filmviewer.standalone.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filmviewer.standalone.ui.MainUiState
import com.filmviewer.standalone.ui.common.FilmActionButton
import com.filmviewer.standalone.ui.common.FilmFilterChip
import com.filmviewer.standalone.ui.common.FilmTextField
import com.filmviewer.standalone.ui.common.PosterCard
import com.filmviewer.standalone.ui.common.rememberResponsiveMetrics
import com.filmviewer.standalone.ui.theme.LocalFilmPalette
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: MainUiState,
    onQueryChange: (String) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onSearch: (Int) -> Unit,
    onOpenDetail: (Long, String) -> Unit,
    onShowToast: (String) -> Unit
) {
    val pal = LocalFilmPalette.current
    val metrics = rememberResponsiveMetrics()
    val isCompact = metrics.isCompactWidth
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    fun submitSearch() {
        keyboard?.hide()
        if (!metrics.isTv) focusManager.clearFocus()
        onSearch(1)
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onQueryChange(spoken)
                onSearch(1)
            }
        }
    }

    fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.ITALIAN)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Pronuncia il titolo da cercare")
        }
        runCatching { voiceLauncher.launch(intent) }
            .onFailure { onShowToast("Ricerca vocale non disponibile su questo dispositivo") }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = metrics.sidePadding,
                vertical = if (metrics.isTv) 14.dp else 14.dp
            )
    ) {
        Text(
            text = "Cerca nel Catalogo",
            color = pal.text,
            fontSize = metrics.sectionTitleSize,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            FilmTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                placeholder = "Cerca film o serie...",
                imeAction = ImeAction.Search,
                onImeAction = { submitSearch() },
                leadingIcon = if (isCompact) {
                    { Icon(Icons.Default.Search, contentDescription = null, tint = pal.text2) }
                } else null,
                trailingIcon = if (isCompact) {
                    {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Pulisci", tint = pal.text2)
                            }
                        } else {
                            IconButton(onClick = { startVoiceSearch() }) {
                                Icon(Icons.Default.Mic, contentDescription = "Ricerca vocale", tint = pal.accentHover)
                            }
                        }
                    }
                } else null,
                modifier = Modifier.weight(1f)
            )

            FilmActionButton(
                label = "Cerca",
                icon = if (isCompact) null else Icons.Default.Search,
                compact = isCompact,
                onClick = { submitSearch() }
            )

            if (!isCompact) {
                FilmActionButton(
                    label = if (metrics.isTv) "Voce" else "",
                    icon = Icons.Default.Mic,
                    primary = false,
                    onClick = { startVoiceSearch() }
                )
            }
        }

        Spacer(Modifier.height(if (metrics.isTv) 8.dp else 12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 7.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 6.dp else 8.dp)
        ) {
            FilmFilterChip("Tutti", state.searchTypeFilter == "all") { onTypeFilterChange("all") }
            FilmFilterChip("Film", state.searchTypeFilter == "movie") { onTypeFilterChange("movie") }
            FilmFilterChip("Serie TV", state.searchTypeFilter == "tv") { onTypeFilterChange("tv") }
        }
        Spacer(Modifier.height(if (metrics.isTv) 10.dp else 14.dp))

        if (state.isSearching && state.searchResults.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = pal.accent)
            }
        } else if (!state.searchError.isNullOrBlank()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.searchError, color = pal.danger)
            }
        } else if (state.searchResults.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.searchQuery.isBlank()) "Scrivi un titolo o usa la voce per iniziare" else "Nessun risultato trovato",
                    color = pal.text2,
                    fontSize = if (metrics.isTv) 11.sp else 15.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (metrics.isTv) 108.dp else 132.dp),
                horizontalArrangement = Arrangement.spacedBy(if (metrics.isTv) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (metrics.isTv) 12.dp else 18.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(state.searchResults, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        width = metrics.cardWidth,
                        height = metrics.cardHeight,
                        fillCellWidth = true,
                        onClick = { onOpenDetail(item.id, item.slug) }
                    )
                }

                if (state.searchPage < state.searchLastPage) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                            FilmActionButton(
                                label = if (state.isSearching) "Caricamento..." else "Carica altri",
                                primary = false,
                                onClick = { if (!state.isSearching) onSearch(state.searchPage + 1) }
                            )
                        }
                    }
                }
            }
        }
    }
}
