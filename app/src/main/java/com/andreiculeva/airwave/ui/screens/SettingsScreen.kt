package com.andreiculeva.airwave.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.BuildConfig
import com.andreiculeva.airwave.data.Station
import com.andreiculeva.airwave.data.ThemeMode
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val graph = AirwaveApp.graph
    val settings = graph.settings
    val context = LocalContext.current
    val theme by settings.theme.collectAsState()
    val dynamic by settings.dynamicColor.collectAsState()
    val autoCar by settings.autoPlayInCar.collectAsState()
    val resumeLaunch by settings.resumeOnLaunch.collectAsState()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val count = runCatching {
                val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                graph.library.importStations(parsePlaylist(text))
            }.getOrDefault(-1)
            val msg = if (count >= 0) "Imported $count stations" else "Couldn't read that file"
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            Group("Appearance")
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (mode, label) ->
                    FilterChip(selected = theme == mode, onClick = { settings.setTheme(mode) }, label = { Text(label) })
                }
            }
            ToggleRow(Icons.Rounded.Palette, "Colors from wallpaper", "Use Material You colors (Android 12+)", dynamic) { settings.setDynamicColor(it) }

            Group("Playback")
            ToggleRow(
                Icons.Rounded.DirectionsCar,
                "Auto-play in Android Auto",
                "When the car connects, continue the station you were listening to",
                autoCar,
            ) { settings.setAutoPlayInCar(it) }
            ToggleRow(
                Icons.Rounded.PlayCircle,
                "Play when the app opens",
                "Start your last station automatically",
                resumeLaunch,
            ) { settings.setResumeOnLaunch(it) }

            Group("Your stations")
            ActionRow(Icons.Rounded.FileUpload, "Export favorites", "Save as an M3U playlist") { exportFavorites(context) }
            ActionRow(Icons.Rounded.FileDownload, "Import stations", "From an M3U or PLS playlist (e.g. exported from Transistor)") {
                importLauncher.launch(arrayOf("*/*"))
            }

            Group("About")
            ActionRow(Icons.Rounded.Info, "Airwave ${BuildConfig.VERSION_NAME}", "Based on Transistor by y20k (MIT license). Station directory by radio-browser.info.") {}
            Text(
                "Android Auto tip: apps installed outside the Play Store are hidden in the car until you enable " +
                    "Android Auto → Settings → tap \"Version\" 10× → ⋮ → Developer settings → \"Unknown sources\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun Group(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun exportFavorites(context: Context) {
    val favorites = AirwaveApp.graph.library.favorites.value
    if (favorites.isEmpty()) {
        Toast.makeText(context, "No favorites yet", Toast.LENGTH_SHORT).show()
        return
    }
    val text = buildString {
        appendLine("#EXTM3U")
        favorites.forEach { s ->
            appendLine("#EXTINF:-1,${s.name}")
            appendLine(s.streamUrl)
        }
    }
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "Airwave favorites.m3u").apply { writeText(text) }
    val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("audio/x-mpegurl")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Export favorites"))
}

/** Reads M3U (#EXTINF) and PLS playlists into custom stations. */
fun parsePlaylist(text: String): List<Station> {
    val result = mutableListOf<Station>()
    val lines = text.lines().map { it.trim() }
    if (lines.any { it.startsWith("File", ignoreCase = true) && it.contains('=') }) {
        val files = mutableMapOf<String, String>()
        val titles = mutableMapOf<String, String>()
        lines.forEach { l ->
            val key = l.substringBefore('=')
            val value = l.substringAfter('=', "").trim()
            when {
                key.startsWith("File", true) -> files[key.drop(4)] = value
                key.startsWith("Title", true) -> titles[key.drop(5)] = value
            }
        }
        files.forEach { (n, url) -> if (url.startsWith("http")) result += custom(titles[n] ?: url, url) }
    } else {
        var pendingName: String? = null
        lines.forEach { l ->
            when {
                l.startsWith("#EXTINF", ignoreCase = true) -> pendingName = l.substringAfter(',', "").trim().ifEmpty { null }
                l.startsWith("http", ignoreCase = true) -> { result += custom(pendingName ?: l, l); pendingName = null }
            }
        }
    }
    return result
}

private fun custom(name: String, url: String) = Station(
    uuid = "custom-" + UUID.randomUUID().toString(),
    name = name,
    streamUrl = url,
    hls = url.contains(".m3u8", ignoreCase = true),
    custom = true,
)
