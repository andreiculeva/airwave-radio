package com.andreiculeva.airwave.ui.screens

import androidx.compose.ui.res.pluralStringResource
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.ui.components.ErrorBox
import com.andreiculeva.airwave.ui.components.Load
import com.andreiculeva.airwave.ui.components.LoadingBox
import com.andreiculeva.airwave.ui.components.favoriteIds
import com.andreiculeva.airwave.ui.components.playerState
import com.andreiculeva.airwave.ui.components.rememberLoader
import com.andreiculeva.airwave.ui.components.stationItems

/** Paged list of stations for a country, genre, language or the global top list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationListScreen(kind: String, value: String, title: String, contentPadding: PaddingValues, onBack: () -> Unit) {
    val graph = AirwaveApp.graph
    val player = playerState()
    val favIds = favoriteIds()
    val stations = remember(kind, value) { mutableStateListOf<Station>() }
    var page by remember(kind, value) { mutableStateOf(0) }
    var endReached by remember(kind, value) { mutableStateOf(false) }
    var loading by remember(kind, value) { mutableStateOf(false) }
    var error by remember(kind, value) { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val pageSize = 60
    val loadFailedText = stringResource(R.string.load_failed)

    LaunchedEffect(kind, value, page, attempt) {
        if (endReached) return@LaunchedEffect
        loading = true
        error = null
        try {
            val offset = page * pageSize
            val result = when (kind) {
                "top" -> if (page == 0) graph.api.top(200) else emptyList()
                "country" -> graph.api.search(countryCode = value, limit = pageSize, offset = offset)
                "tag" -> graph.api.search(tag = value, limit = pageSize, offset = offset)
                "language" -> graph.api.search(language = value, limit = pageSize, offset = offset)
                else -> emptyList()
            }
            graph.library.remember(result)
            val known = stations.map { it.uuid }.toHashSet()
            stations.addAll(result.filter { known.add(it.uuid) })
            if (result.isEmpty() || kind == "top") endReached = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = loadFailedText
        }
        loading = false
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 10
        }
    }
    LaunchedEffect(shouldLoadMore, loading) {
        if (shouldLoadMore && !loading && !endReached && error == null && stations.isNotEmpty()) page++
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            state = listState,
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            if (stations.isNotEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        FilledTonalButton(onClick = { graph.player.play(stations.first(), stations.toList()) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.play))
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(onClick = { stations.toList().let { l -> graph.player.play(l.random(), l) } }) {
                            Icon(Icons.Rounded.Shuffle, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.surprise_me))
                        }
                    }
                }
            }
            stationItems(stations.toList(), player, favIds)
            when {
                error != null -> item { ErrorBox(error!!, { attempt++ }) }
                loading -> item { LoadingBox() }
                stations.isEmpty() && endReached -> item {
                    Text(stringResource(R.string.no_results_title), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

data class DirectoryEntry(val value: String, val label: String, val count: Int, val badge: String?)

/** Countries, languages or all genres, with a quick filter field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectoryScreen(
    type: String,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenList: (kind: String, value: String, title: String) -> Unit,
) {
    val graph = AirwaveApp.graph
    val title = stringResource(when (type) { "countries" -> R.string.countries; "languages" -> R.string.languages; else -> R.string.genres })
    var filter by rememberSaveable { mutableStateOf("") }
    val loader = rememberLoader(type) {
        when (type) {
            "countries" -> graph.api.countries().map {
                val local = java.util.Locale("", it.code).displayCountry.ifBlank { it.name }
                DirectoryEntry(it.code, local, it.stationCount, it.code.uppercase())
            }
                .sortedWith(compareByDescending<DirectoryEntry> { it.value.equals(graph.countryCode, true) }.thenBy { it.label })
            "languages" -> graph.api.languages().map { DirectoryEntry(it.name, it.name.replaceFirstChar { c -> c.uppercase() }, it.stationCount, null) }
            else -> graph.api.tags().map { DirectoryEntry(it.name, it.name.replaceFirstChar { c -> c.uppercase() }, it.stationCount, null) }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            TextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text(stringResource(R.string.filter)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when (val s = loader.state) {
                Load.Loading -> LoadingBox()
                is Load.Failed -> ErrorBox(s.message, loader.retry)
                is Load.Ok -> {
                    val shown = remember(s.data, filter) {
                        if (filter.isBlank()) s.data else s.data.filter { it.label.contains(filter.trim(), ignoreCase = true) }
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
                        items(shown) { e ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val kind = when (type) { "countries" -> "country"; "languages" -> "language"; else -> "tag" }
                                        onOpenList(kind, e.value, e.label)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                e.badge?.let { badge ->
                                    androidx.compose.material3.Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.width(40.dp),
                                    ) {
                                        Text(
                                            badge,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 4.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(16.dp))
                                }
                                Text(e.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Text(pluralStringResource(R.plurals.station_count, e.count, e.count), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
