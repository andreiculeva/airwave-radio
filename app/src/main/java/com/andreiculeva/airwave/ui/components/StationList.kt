package com.andreiculeva.airwave.ui.components

import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.playback.PlayerUiState

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

class Loader<T>(val state: Load<T>, val retry: () -> Unit)

/** Runs [block] when [key] changes and exposes Loading/Ok/Failed plus a retry action. */
@Composable
fun <T> rememberLoader(key: Any?, block: suspend () -> T): Loader<T> {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    val errorText = stringResource(R.string.directory_error)
    LaunchedEffect(key, attempt) {
        state = Load.Loading
        state = try {
            Load.Ok(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(errorText)
        }
    }
    return Loader(state) { attempt++ }
}

@Composable
fun favoriteIds(): Set<String> {
    val favorites by AirwaveApp.graph.library.favorites.collectAsState()
    return remember(favorites) { favorites.map { it.uuid }.toHashSet() }
}

@Composable
fun playerState(): PlayerUiState {
    val state by AirwaveApp.graph.player.state.collectAsState()
    return state
}

/** Station rows inside a LazyColumn; tapping one queues the whole list so next/previous work. */
fun LazyListScope.stationItems(
    stations: List<Station>,
    player: PlayerUiState,
    favorites: Set<String>,
    onLongClick: ((Station) -> Unit)? = null,
) {
    val unique = stations.distinctBy { it.uuid }
    items(unique, key = { it.uuid }) { station ->
        val isCurrent = player.station?.uuid == station.uuid
        StationRow(
            station = station,
            isCurrent = isCurrent,
            isPlaying = isCurrent && player.isPlaying,
            isFavorite = station.uuid in favorites,
            onClick = {
                if (isCurrent) AirwaveApp.graph.player.togglePlay()
                else AirwaveApp.graph.player.play(station, unique)
            },
            onToggleFavorite = { AirwaveApp.graph.library.toggleFavorite(station) },
            onLongClick = { (onLongClick ?: { s: Station -> com.andreiculeva.airwave.ui.screens.StationMenu.open(s) })(station) },
        )
    }
}
