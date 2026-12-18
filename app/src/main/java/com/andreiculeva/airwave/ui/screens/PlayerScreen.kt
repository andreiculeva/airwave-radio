package com.andreiculeva.airwave.ui.screens

import androidx.compose.material.icons.rounded.MoreVert
import com.andreiculeva.airwave.ui.components.statusLabel
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.ui.components.FavoriteButton
import com.andreiculeva.airwave.ui.components.StationArtwork
import com.andreiculeva.airwave.ui.components.colorFor
import com.andreiculeva.airwave.ui.components.favoriteIds
import com.andreiculeva.airwave.ui.components.playerState
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val graph = AirwaveApp.graph
    val state = playerState()
    val station = state.station ?: run { LaunchedEffect(Unit) { onClose() }; return }
    val favIds = favoriteIds()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var showSleep by remember { mutableStateOf(false) }
    var showLogo by remember { mutableStateOf(false) }
    val logos by graph.library.logos.collectAsState()
    val logo = logos[station.uuid] ?: station.favicon

    // Background color taken from the station logo
    var accent by remember(station.uuid) { mutableStateOf(colorFor(station.name)) }
    LaunchedEffect(logo) {
        if (logo.isBlank()) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(logo).allowHardware(false).build()
        val result = context.imageLoader.execute(request)
        if (result is SuccessResult) {
            runCatching {
                val palette = Palette.from(result.drawable.toBitmap(128, 128)).generate()
                val swatch = palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
                swatch?.let { accent = Color(it.rgb) }
            }
        }
    }
    val bg by animateColorAsState(accent, tween(600), label = "bg")
    val darkBase = Color(0xFF0E0F1C)
    val onBg = Color.White

    // countdown for the sleep timer
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.sleepAt) {
        while (state.sleepAt > 0) { now = System.currentTimeMillis(); delay(1000) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0.95f).blendOver(darkBase), darkBase)))
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.close), tint = onBg, modifier = Modifier.size(32.dp)) }
                Text(
                    stringResource(R.string.now_playing).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = onBg.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    val text = context.getString(R.string.share_text, station.name) +
                        (state.streamTitle?.let { " — $it" } ?: "") +
                        (if (station.homepage.isNotBlank()) "\n${station.homepage}" else "")
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }) { Icon(Icons.Rounded.Share, stringResource(R.string.share), tint = onBg) }
                IconButton(onClick = { StationMenu.open(station) }) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.settings), tint = onBg)
                }
            }

            Spacer(Modifier.weight(0.6f))
            Box(contentAlignment = Alignment.BottomEnd, modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth(0.82f)) {
                StationArtwork(
                    station, size = null, corner = 28.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(24.dp, RoundedCornerShape(28.dp))
                        .clickable { showLogo = true },
                )
                FilledIconButton(
                    onClick = { showLogo = true },
                    modifier = Modifier.padding(10.dp).size(40.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = darkBase.copy(alpha = 0.7f), contentColor = onBg),
                ) { Icon(Icons.Rounded.Edit, stringResource(R.string.change_logo), modifier = Modifier.size(20.dp)) }
            }
            Spacer(Modifier.weight(0.5f))

            Text(
                station.name,
                style = MaterialTheme.typography.headlineMedium,
                color = onBg,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            AnimatedContent(
                targetState = state.streamTitle ?: statusLabel(state),
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
                label = "title",
            ) { text ->
                val song = state.streamTitle
                Text(
                    text,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (state.isReconnecting) Color(0xFFFFB4AB) else onBg.copy(alpha = 0.8f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    // tap the song name to copy it
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (song != null && text == song) Modifier.clickable { com.andreiculeva.airwave.ui.components.copySong(context, song) } else Modifier)
                        .padding(vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                val liveLabel = stringResource(R.string.live)
                val chips = buildList {
                    if (state.isPlaying) add(liveLabel)
                    if (station.country.isNotBlank()) add(station.country)
                    addAll(station.tagList.take(2))
                    if (station.quality.isNotBlank()) add(station.quality)
                }
                chips.forEach { label ->
                    Surface(color = onBg.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
                        Text(label, color = onBg.copy(alpha = 0.9f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }

            Spacer(Modifier.weight(0.6f))

            // Main controls
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { graph.player.previous() }, enabled = state.hasQueue, modifier = Modifier.size(64.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous_station), tint = onBg.copy(alpha = if (state.hasQueue) 1f else 0.3f), modifier = Modifier.size(40.dp))
                }
                Box(contentAlignment = Alignment.Center) {
                    if (state.wantsToPlay && (state.isBuffering || state.isReconnecting)) {
                        CircularProgressIndicator(Modifier.size(96.dp), color = onBg, strokeWidth = 3.dp)
                    }
                    FilledIconButton(
                        onClick = { graph.player.togglePlay() },
                        modifier = Modifier.size(84.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = onBg, contentColor = darkBase),
                    ) {
                        Icon(
                            if (state.wantsToPlay) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            stringResource(if (state.wantsToPlay) R.string.pause else R.string.play),
                            modifier = Modifier.size(48.dp),
                        )
                    }
                }
                IconButton(onClick = { graph.player.next() }, enabled = state.hasQueue, modifier = Modifier.size(64.dp)) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.next_station), tint = onBg.copy(alpha = if (state.hasQueue) 1f else 0.3f), modifier = Modifier.size(40.dp))
                }
            }

            Spacer(Modifier.height(20.dp))

            // Secondary actions
            Row(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FavoriteButton(station.uuid in favIds, { graph.library.toggleFavorite(station) }, tint = if (station.uuid in favIds) Color(0xFFFF7A90) else onBg)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSleep = true }) {
                        Icon(Icons.Rounded.Bedtime, stringResource(R.string.sleep_timer), tint = if (state.sleepAt > 0) Color(0xFFFFD479) else onBg)
                    }
                    if (state.sleepAt > 0) {
                        val left = ((state.sleepAt - now) / 1000).coerceAtLeast(0)
                        Text("%d:%02d".format(left / 60, left % 60), color = Color(0xFFFFD479), style = MaterialTheme.typography.labelLarge)
                    }
                }
                IconButton(
                    onClick = { runCatching { uriHandler.openUri(station.homepage) } },
                    enabled = station.homepage.startsWith("http"),
                ) { Icon(Icons.Rounded.Public, stringResource(R.string.website), tint = onBg.copy(alpha = if (station.homepage.startsWith("http")) 1f else 0.3f)) }
            }
        }
    }

    if (showLogo) LogoDialog(station) { showLogo = false }
    if (showSleep) SleepTimerDialog(state.sleepAt > 0, { graph.player.setSleepTimer(it) }) { showSleep = false }
}

private fun Color.blendOver(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
        alpha = 1f,
    ).let { c -> if (c.luminance() > 0.45f) Color(c.red * 0.6f, c.green * 0.6f, c.blue * 0.6f) else c }
}
