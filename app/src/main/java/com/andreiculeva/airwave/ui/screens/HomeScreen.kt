package com.andreiculeva.airwave.ui.screens

import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.ui.components.EmptyState
import com.andreiculeva.airwave.ui.components.ErrorBox
import com.andreiculeva.airwave.ui.components.Load
import com.andreiculeva.airwave.ui.components.LoadingBox
import com.andreiculeva.airwave.ui.components.SectionHeader
import com.andreiculeva.airwave.ui.components.StationRow
import com.andreiculeva.airwave.ui.components.StationTile
import com.andreiculeva.airwave.ui.components.favoriteIds
import com.andreiculeva.airwave.ui.components.playerState
import com.andreiculeva.airwave.ui.components.rememberLoader
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(contentPadding: PaddingValues, onOpenSettings: () -> Unit, onOpenList: (kind: String, value: String, title: String) -> Unit) {
    val graph = AirwaveApp.graph
    val favorites by graph.library.favorites.collectAsState()
    val recents by graph.library.recents.collectAsState()
    val player = playerState()
    val favIds = favoriteIds()
    var showAdd by remember { mutableStateOf(false) }
    var optionsFor by remember { mutableStateOf<Station?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(greeting()), style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    IconButton(onClick = { showAdd = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.add_station_by_link)) }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { inner ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (recents.isNotEmpty()) {
                fullWidth {
                    SectionHeader(stringResource(R.string.recently_played), stringResource(R.string.clear)) { graph.library.clearRecents() }
                }
                fullWidth {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(recents.take(15), key = { "r" + it.uuid }) { s ->
                            val current = player.station?.uuid == s.uuid
                            StationTile(
                                s, current, current && player.isPlaying,
                                onClick = { if (current) graph.player.togglePlay() else graph.player.play(s, recents) },
                                modifier = Modifier.width(104.dp),
                            )
                        }
                    }
                }
            }

            if (favorites.isNotEmpty()) {
                fullWidth { SectionHeader(stringResource(R.string.favorites)) }
                items(favorites, key = { "f" + it.uuid }) { s ->
                    val current = player.station?.uuid == s.uuid
                    StationTile(
                        s, current, current && player.isPlaying,
                        onClick = { if (current) graph.player.togglePlay() else graph.player.play(s, favorites) },
                        onLongClick = { optionsFor = s },
                    )
                }
                fullWidth {
                    Text(
                        stringResource(R.string.favorites_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            } else {
                fullWidth {
                    EmptyState(
                        Icons.Rounded.FavoriteBorder,
                        stringResource(R.string.favorites_empty_title),
                        stringResource(R.string.favorites_empty_body),
                    )
                }
                nearYou(player.station?.uuid, player.isPlaying, favIds, onOpenList)
            }
        }
    }

    if (showAdd) AddStationDialog { showAdd = false }
    optionsFor?.let { FavoriteOptionsDialog(it) { optionsFor = null } }
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

private fun LazyGridScope.nearYou(
    currentUuid: String?,
    isPlaying: Boolean,
    favIds: Set<String>,
    onOpenList: (String, String, String) -> Unit,
) {
    val graph = AirwaveApp.graph
    fullWidth {
        SectionHeader(stringResource(R.string.popular_in, graph.countryName), stringResource(R.string.see_all)) {
            onOpenList("country", graph.countryCode, graph.countryName)
        }
    }
    fullWidth {
        val loader = rememberLoader(graph.countryCode) { graph.api.search(countryCode = graph.countryCode, limit = 15) }
        when (val s = loader.state) {
            Load.Loading -> LoadingBox()
            is Load.Failed -> ErrorBox(s.message, loader.retry)
            is Load.Ok -> androidx.compose.foundation.layout.Column {
                s.data.forEach { st ->
                    val current = currentUuid == st.uuid
                    StationRow(
                        st, current, current && isPlaying, st.uuid in favIds,
                        onClick = { if (current) graph.player.togglePlay() else graph.player.play(st, s.data) },
                        onToggleFavorite = { graph.library.toggleFavorite(st) },
                    )
                }
            }
        }
    }
}

private fun greeting(): Int = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> R.string.greeting_morning
    in 12..17 -> R.string.greeting_afternoon
    else -> R.string.greeting_evening
}
