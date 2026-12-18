package com.andreiculeva.airwave.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.pluralStringResource
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.ui.components.EmptyState
import com.andreiculeva.airwave.ui.components.ErrorBox
import com.andreiculeva.airwave.ui.components.LoadingBox
import com.andreiculeva.airwave.ui.components.SectionHeader
import com.andreiculeva.airwave.ui.components.favoriteIds
import com.andreiculeva.airwave.ui.components.playerState
import com.andreiculeva.airwave.ui.components.stationItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    contentPadding: PaddingValues,
    onOpenList: (kind: String, value: String, title: String) -> Unit,
    onOpenDirectory: (String) -> Unit,
) {
    val graph = AirwaveApp.graph
    val player = playerState()
    val favIds = favoriteIds()
    // kept outside the screen so coming back shows the same results, at the same scroll position
    var query by rememberSaveable { mutableStateOf(SearchMemory.query) }
    var results by remember { mutableStateOf(if (SearchMemory.query == query) SearchMemory.results else null) }
    var streamLink by remember { mutableStateOf(if (SearchMemory.query == query) SearchMemory.link else null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(SearchMemory.scrollIndex, SearchMemory.scrollOffset)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            SearchMemory.scrollIndex = listState.firstVisibleItemIndex
            SearchMemory.scrollOffset = listState.firstVisibleItemScrollOffset
        }
    }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var recentSearches by remember { mutableStateOf(graph.settings.recentSearches) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(query, attempt) {
        val q = query.trim()
        if (q.length < 2) {
            results = null; streamLink = null; loading = false; failed = false
            SearchMemory.save(query, null, null)
            return@LaunchedEffect
        }
        // already have these results (coming back to the page): don't search again
        if (attempt == 0 && SearchMemory.query == query && SearchMemory.results != null && results != null) return@LaunchedEffect
        SearchMemory.scrollIndex = 0; SearchMemory.scrollOffset = 0
        delay(300) // debounce while typing
        loading = true
        failed = false
        results = try {
            val r = graph.search.search(q)
            streamLink = r.streamLink
            r.stations
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true; null
        }
        loading = false
        if (!failed) SearchMemory.save(query, results, streamLink)
        runCatching { listState.scrollToItem(0) } // new results start at the top
    }

    fun commit(q: String) {
        val clean = q.trim()
        if (clean.length < 2) return
        recentSearches = (listOf(clean) + recentSearches.filterNot { it.equals(clean, true) }).take(8)
        graph.settings.recentSearches = recentSearches
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, stringResource(R.string.clear)) }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { commit(query); keyboard?.hide() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .focusRequester(focus),
        )

        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            val r = results
            when {
                query.trim().length < 2 -> {
                    if (recentSearches.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.recent_searches), stringResource(R.string.clear)) { recentSearches = emptyList(); graph.settings.recentSearches = emptyList() } }
                        item {
                            FlowRow(
                                Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                recentSearches.forEach { s ->
                                    AssistChip(onClick = { query = s }, label = { Text(s) }, leadingIcon = { Icon(Icons.Rounded.History, null) })
                                }
                            }
                        }
                    }
                    exploreItems(player, onOpenList, onOpenDirectory)
                }
                failed -> item { ErrorBox(stringResource(R.string.search_failed), { attempt++ }) }
                loading && r == null -> item { LoadingBox() }
                r != null && r.isEmpty() -> item {
                    EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_results_title), stringResource(R.string.no_results_body))
                }
                r != null -> {
                    streamLink?.let { link -> item { PlayLinkRow(link) } }
                    item {
                        Text(
                            pluralStringResource(R.plurals.station_count, r.size, r.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    stationItems(r, player, favIds)
                }
            }
        }
    }

    // remember what people actually played from
    LaunchedEffect(player.station?.uuid) {
        if (results?.any { it.uuid == player.station?.uuid } == true) commit(query)
    }
}

/** "Play this stream link" when the search box contains a URL. */
@Composable
private fun PlayLinkRow(link: String) {
    val graph = AirwaveApp.graph
    androidx.compose.material3.Surface(
        onClick = {
            val existing = (graph.library.favorites.value + graph.library.recents.value).firstOrNull { it.streamUrl == link }
            val station = existing ?: Station(
                uuid = "custom-" + java.util.UUID.randomUUID().toString(),
                name = android.net.Uri.parse(link).host ?: link,
                streamUrl = link,
                hls = link.contains(".m3u8", ignoreCase = true),
                custom = true,
            )
            graph.player.play(station)
            kotlinx.coroutines.MainScope().launch { runCatching { com.andreiculeva.airwave.data.Importer.fillMissingLogos() } }
        },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Icon(Icons.Rounded.PlayCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.play_link), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(link, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** The last search, so returning to the page restores it instantly. */
object SearchMemory {
    var query = ""
    var results: List<Station>? = null
    var link: String? = null
    var scrollIndex = 0
    var scrollOffset = 0
    fun save(q: String, r: List<Station>?, l: String?) { query = q; results = r; link = l }
}
