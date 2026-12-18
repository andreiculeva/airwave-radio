@file:Suppress("DEPRECATION")

package com.andreiculeva.airwave.ui.screens

import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.foundation.layout.size
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.playback.PlayerUiState
import com.andreiculeva.airwave.ui.components.ErrorBox
import com.andreiculeva.airwave.ui.components.Load
import com.andreiculeva.airwave.ui.components.LoadingBox
import com.andreiculeva.airwave.ui.components.SectionHeader
import com.andreiculeva.airwave.ui.components.StationTile
import com.andreiculeva.airwave.ui.components.colorFor
import com.andreiculeva.airwave.ui.components.playerState
import com.andreiculeva.airwave.ui.components.rememberLoader

/** Featured genres: radio-browser tag, label, icon. */
data class Genre(val tag: String, val label: Int, val icon: ImageVector)

val FEATURED_GENRES = listOf(
    Genre("pop", R.string.genre_pop, Icons.Rounded.Mic),
    Genre("rock", R.string.genre_rock, Icons.Rounded.Bolt),
    Genre("news", R.string.genre_news, Icons.Rounded.Article),
    Genre("dance", R.string.genre_dance, Icons.Rounded.Nightlife),
    Genre("jazz", R.string.genre_jazz, Icons.Rounded.Piano),
    Genre("classical", R.string.genre_classical, Icons.Rounded.LibraryMusic),
    Genre("electronic", R.string.genre_electronic, Icons.Rounded.GraphicEq),
    Genre("hip hop", R.string.genre_hiphop, Icons.Rounded.Headphones),
    Genre("80s", R.string.genre_80s, Icons.Rounded.Album),
    Genre("chillout", R.string.genre_chillout, Icons.Rounded.Spa),
    Genre("talk", R.string.genre_talk, Icons.Rounded.Forum),
    Genre("sports", R.string.genre_sports, Icons.Rounded.SportsSoccer),
    Genre("oldies", R.string.genre_oldies, Icons.Rounded.Radio),
    Genre("lounge", R.string.genre_lounge, Icons.Rounded.LocalBar),
    Genre("country", R.string.genre_country, Icons.Rounded.Landscape),
    Genre("latin", R.string.genre_latin, Icons.Rounded.Celebration),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    contentPadding: PaddingValues,
    onOpenList: (kind: String, value: String, title: String) -> Unit,
    onOpenDirectory: (String) -> Unit,
) {
    val graph = AirwaveApp.graph
    val player = playerState()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.explore), style = MaterialTheme.typography.headlineSmall) }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            exploreItems(player, onOpenList, onOpenDirectory)
        }
    }
}

@Composable
private fun StationCarousel(key: String, player: PlayerUiState, load: suspend () -> List<Station>) {
    val graph = AirwaveApp.graph
    val loader = rememberLoader(key) { load().also { graph.library.remember(it) } }
    when (val s = loader.state) {
        Load.Loading -> LoadingBox(Modifier.height(150.dp))
        is Load.Failed -> ErrorBox(s.message, loader.retry)
        is Load.Ok -> LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(s.data.distinctBy { it.uuid }, key = { it.uuid }) { st ->
                val current = player.station?.uuid == st.uuid
                StationTile(
                    st, current, current && player.isPlaying,
                    onClick = { if (current) graph.player.togglePlay() else graph.player.play(st, s.data) },
                    modifier = Modifier.width(112.dp),
                    onLongClick = { StationMenu.open(st) },
                )
            }
        }
    }
}

@Composable
fun GenreCard(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val base = colorFor(label)
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), modifier = modifier.height(76.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(base, base.copy(alpha = 0.7f))))
                .padding(14.dp),
        ) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.align(Alignment.TopStart))
            Icon(icon, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.BottomEnd).size(30.dp))
        }
    }
}

@Composable
private fun BrowseRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The explore page's content, shown under the search bar when nothing is typed. */
fun androidx.compose.foundation.lazy.LazyListScope.exploreItems(
    player: PlayerUiState,
    onOpenList: (kind: String, value: String, title: String) -> Unit,
    onOpenDirectory: (String) -> Unit,
) {
    val graph = AirwaveApp.graph
    item {
        SectionHeader(stringResource(R.string.popular_in, graph.countryName), stringResource(R.string.see_all)) {
            onOpenList("country", graph.countryCode, graph.countryName)
        }
        StationCarousel(graph.countryCode, player) { graph.api.search(countryCode = graph.countryCode, limit = 25) }
    }
    item {
        val trending = stringResource(R.string.trending_worldwide)
        SectionHeader(trending, stringResource(R.string.see_all)) { onOpenList("top", "", trending) }
        StationCarousel("top", player) { graph.api.top(25) }
    }
    item {
        SectionHeader(stringResource(R.string.genres), stringResource(R.string.all_genres)) { onOpenDirectory("genres") }
    }
    items(FEATURED_GENRES.chunked(2)) { row ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            row.forEach { genre ->
                val label = stringResource(genre.label)
                GenreCard(label, genre.icon, Modifier.weight(1f)) { onOpenList("tag", genre.tag, label) }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    item {
        SectionHeader(stringResource(R.string.browse_directory))
        BrowseRow(Icons.Rounded.Public, stringResource(R.string.countries), stringResource(R.string.countries_sub)) { onOpenDirectory("countries") }
        BrowseRow(Icons.Rounded.Language, stringResource(R.string.languages), stringResource(R.string.languages_sub)) { onOpenDirectory("languages") }
        BrowseRow(Icons.Rounded.Sell, stringResource(R.string.all_tags), stringResource(R.string.all_tags_sub)) { onOpenDirectory("genres") }
        Text(
            stringResource(R.string.directory_credit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp),
        )
    }
}
