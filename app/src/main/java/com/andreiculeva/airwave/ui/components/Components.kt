package com.andreiculeva.airwave.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Radio
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Logos
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.playback.PlayerUiState
import kotlin.math.abs

private val avatarPalette = listOf(
    Color(0xFF6C5CE7), Color(0xFFFF7A59), Color(0xFF00B894), Color(0xFF0984E3),
    Color(0xFFE84393), Color(0xFFFDCB6E), Color(0xFF00CEC9), Color(0xFFD63031),
)

fun colorFor(key: String): Color = avatarPalette[abs(key.hashCode()) % avatarPalette.size]

/**
 * Station logo. Tries the user's own logo or the directory's, then the station website's icon;
 * shows a colorful initial when nothing usable loads (many directory logos are missing or broken).
 */
@Composable
fun StationArtwork(station: Station, size: Dp?, modifier: Modifier = Modifier, corner: Dp = 14.dp) {
    val logos by AirwaveApp.graph.library.logos.collectAsState()
    val primary = logos[station.uuid] ?: station.favicon
    val candidates = remember(primary, station.homepage) {
        listOfNotNull(primary.takeIf { it.isNotBlank() }, Logos.websiteIcon(station.homepage)).distinct()
    }
    var index by remember(candidates) { mutableIntStateOf(0) }
    var loaded by remember(candidates) { mutableStateOf(false) }
    // square-ish logos fill the tile; wide or tall ones are fitted with a small margin
    var squareish by remember(candidates) { mutableStateOf(true) }

    val base = colorFor(station.name)
    val sized = if (size != null) modifier.size(size) else modifier.aspectRatio(1f)
    Box(
        sized
            .clip(RoundedCornerShape(corner))
            .background(
                if (loaded) Brush.linearGradient(listOf(Color.White, Color.White))
                else Brush.linearGradient(listOf(base, base.copy(alpha = 0.65f)))
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            val initial = station.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase()
            if (initial != null) {
                Text(
                    initial,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (size != null) (size.value * 0.42f).sp else 36.sp,
                )
            } else {
                Icon(Icons.Rounded.Radio, null, tint = Color.White, modifier = Modifier.fillMaxSize(0.45f))
            }
        }
        if (index < candidates.size) {
            AsyncImage(
                model = candidates[index],
                contentDescription = null,
                contentScale = if (squareish) ContentScale.Crop else ContentScale.Fit,
                onSuccess = { state ->
                    val d = state.result.drawable
                    // a 16 px favicon blown up looks worse than the initial: try the next source
                    if (d.intrinsicWidth in 1 until Logos.MIN_SIZE) { index++ } else {
                        val w = d.intrinsicWidth; val h = d.intrinsicHeight
                        squareish = w <= 0 || h <= 0 || (w.toFloat() / h) in 0.8f..1.25f
                        loaded = true
                    }
                },
                onError = { loaded = false; index++ },
                modifier = Modifier.fillMaxSize().padding(if (loaded && !squareish) (size?.value?.times(0.06f) ?: 8f).dp else 0.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StationRow(
    station: Station,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            StationArtwork(station, 56.dp)
            if (isCurrent) {
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { EqualizerBars(animate = isPlaying, color = Color.White) }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                station.name,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (station.subtitle.isNotBlank()) {
                Text(
                    station.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FavoriteButton(isFavorite, onToggleFavorite)
    }
}

@Composable
fun FavoriteButton(isFavorite: Boolean, onToggle: () -> Unit, tint: Color? = null) {
    IconButton(onClick = onToggle) {
        Icon(
            if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite),
            tint = tint ?: if (isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Square tile used in grids and horizontal rows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StationTile(
    station: Station,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            StationArtwork(station, size = null, modifier = Modifier.fillMaxWidth(), corner = 18.dp)
            if (isCurrent) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(6.dp),
                ) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        EqualizerBars(animate = isPlaying, color = MaterialTheme.colorScheme.onPrimary, height = 14.dp)
                    }
                }
            }
        }
        Text(
            station.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** Little animated "now playing" bars. */
@Composable
fun EqualizerBars(animate: Boolean, color: Color, height: Dp = 20.dp) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bars = listOf(420, 300, 520).map { duration ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(duration), RepeatMode.Reverse),
            label = "bar",
        )
    }
    Row(Modifier.height(height), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEachIndexed { i, anim ->
            val fraction = if (animate) anim.value else listOf(0.4f, 0.7f, 0.5f)[i]
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight(fraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun MiniPlayer(state: PlayerUiState, onOpen: () -> Unit, onToggle: () -> Unit) {
    val station = state.station ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        onClick = onOpen,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StationArtwork(station, 48.dp, corner = 12.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(station.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val context = androidx.compose.ui.platform.LocalContext.current
                val song = state.streamTitle
                Text(
                    song ?: statusLabel(state),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = if (song != null) Modifier.clickable { copySong(context, song) } else Modifier,
                    color = if (state.isReconnecting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (state.wantsToPlay && (state.isBuffering || state.isReconnecting)) {
                    CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 2.dp)
                }
                IconButton(onClick = onToggle) {
                    Icon(
                        if (state.wantsToPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (state.wantsToPlay) R.string.pause else R.string.play),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun statusLabel(state: PlayerUiState): String {
    val target by AirwaveApp.graph.settings.bufferSeconds.collectAsState()
    return when {
        state.isReconnecting -> stringResource(R.string.status_reconnecting)
        state.wantsToPlay && state.isBuffering && target > 0 ->
            stringResource(R.string.status_filling, minOf(state.bufferedSeconds, target), target)
        state.wantsToPlay && state.isBuffering -> stringResource(R.string.status_connecting)
        state.isPlaying && target > 0 -> stringResource(R.string.status_reserve, state.bufferedSeconds)
        state.isPlaying -> stringResource(R.string.status_live)
        else -> stringResource(R.string.status_paused)
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.WifiOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
