package com.andreiculeva.airwave.ui.screens

import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.rounded.Translate
import androidx.core.os.LocaleListCompat
import androidx.appcompat.app.AppCompatDelegate
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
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
import com.andreiculeva.airwave.data.ThemeMode
import java.io.File
import kotlinx.coroutines.launch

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
    var showLanguages by remember { mutableStateOf(false) }
    var showCarLog by remember { mutableStateOf(false) }
    var showBuffer by remember { mutableStateOf(false) }
    val bufferSeconds by settings.bufferSeconds.collectAsState()
    val currentTag = remember(showLanguages) { AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',') }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val count = com.andreiculeva.airwave.data.Importer.importFile(context, uri)
            val msg = if (count >= 0) context.resources.getQuantityString(R.plurals.imported, count, count)
            else context.getString(R.string.import_error)
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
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
            Group(stringResource(R.string.appearance))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ThemeMode.SYSTEM to R.string.theme_system,
                    ThemeMode.LIGHT to R.string.theme_light,
                    ThemeMode.DARK to R.string.theme_dark,
                ).forEach { (mode, label) ->
                    FilterChip(selected = theme == mode, onClick = { settings.setTheme(mode) }, label = { Text(stringResource(label)) })
                }
            }
            ToggleRow(Icons.Rounded.Palette, stringResource(R.string.dynamic_color), stringResource(R.string.dynamic_color_sub), dynamic) { settings.setDynamicColor(it) }
            ActionRow(
                Icons.Rounded.Translate,
                stringResource(R.string.language),
                APP_LANGUAGES.firstOrNull { it.first == currentTag }?.second ?: stringResource(R.string.language_system),
            ) { showLanguages = true }

            Group(stringResource(R.string.playback))
            ToggleRow(
                Icons.Rounded.DirectionsCar,
                stringResource(R.string.autoplay_car),
                stringResource(R.string.autoplay_car_sub),
                autoCar,
            ) { settings.setAutoPlayInCar(it) }
            ToggleRow(
                Icons.Rounded.PlayCircle,
                stringResource(R.string.play_on_open),
                stringResource(R.string.play_on_open_sub),
                resumeLaunch,
            ) { settings.setResumeOnLaunch(it) }

            ActionRow(
                Icons.Rounded.SignalCellularAlt,
                stringResource(R.string.buffer),
                if (bufferSeconds > 0) stringResource(R.string.buffer_sub_on, bufferSeconds) else stringResource(R.string.buffer_sub_off),
            ) { showBuffer = true }
            ActionRow(Icons.Rounded.DirectionsCar, stringResource(R.string.car_log), stringResource(R.string.car_log_sub)) { showCarLog = true }

            Group(stringResource(R.string.your_stations))
            ActionRow(Icons.Rounded.FileUpload, stringResource(R.string.export), stringResource(R.string.export_sub)) { exportFavorites(context) }
            ActionRow(Icons.Rounded.FileDownload, stringResource(R.string.import_stations), stringResource(R.string.import_sub)) {
                importLauncher.launch(arrayOf("*/*"))
            }

            Group(stringResource(R.string.about))
            UpdateRow()
            ActionRow(Icons.Rounded.Info, "Airwave ${BuildConfig.VERSION_NAME}", stringResource(R.string.about_sub)) {}
            Text(
                stringResource(R.string.aa_tip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
    if (showLanguages) LanguageDialog(currentTag) { showLanguages = false }
    if (showCarLog) CarLogDialog { showCarLog = false }
    if (showBuffer) BufferDialog(bufferSeconds, { settings.setBufferSeconds(it) }) { showBuffer = false }
}

@Composable
private fun BufferDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.buffer)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.buffer_explain), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(top = 8.dp))
                listOf(0, 10, 30, 60, 120).forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(s); onDismiss() }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == s, onClick = { onPick(s); onDismiss() })
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (s == 0) stringResource(R.string.buffer_off) else stringResource(R.string.buffer_seconds, s),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun CarLogDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember { com.andreiculeva.airwave.playback.CarLog.text() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.car_log)) },
        text = {
            Text(
                text.ifBlank { stringResource(R.string.car_log_empty) },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }) { Text(stringResource(R.string.share)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** Languages the app is translated into, each written in its own language. */
val APP_LANGUAGES = listOf(
    "en" to "English", "it" to "Italiano", "ro" to "Română", "es" to "Español", "fr" to "Français",
    "de" to "Deutsch", "pt" to "Português", "ru" to "Русский", "uk" to "Українська", "pl" to "Polski",
    "nl" to "Nederlands", "tr" to "Türkçe",
)

@Composable
private fun LanguageDialog(current: String, onDismiss: () -> Unit) {
    fun pick(tag: String) {
        onDismiss()
        AppCompatDelegate.setApplicationLocales(
            if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (listOf("" to stringResource(R.string.language_system)) + APP_LANGUAGES).forEach { (tag, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { pick(tag) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == tag, onClick = { pick(tag) })
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val APK_URL = "https://github.com/andreiculeva/airwave-radio/releases/download/latest/Airwave.apk"
private const val RELEASE_API = "https://api.github.com/repos/andreiculeva/airwave-radio/releases/tags/latest"

/** Checks GitHub for a newer build; tapping downloads the latest APK. */
@Composable
private fun UpdateRow() {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val current = BuildConfig.VERSION_CODE
    var latest by remember { mutableStateOf<Int?>(null) }
    var checked by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        latest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val request = okhttp3.Request.Builder().url(RELEASE_API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", AirwaveApp.graph.userAgent).build()
                AirwaveApp.graph.apiClient.newCall(request).execute().use { r ->
                    // release title is "Airwave (build N)"
                    Regex("build (\\d+)").find(r.body?.string().orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                }
            }.getOrNull()
        }
        checked = true
    }
    val newer = latest?.let { it > current } == true
    val subtitle = when {
        !checked -> stringResource(R.string.update_checking)
        newer -> stringResource(R.string.update_available, latest!!)
        latest != null -> stringResource(R.string.update_current, current)
        else -> stringResource(R.string.update_tap)
    }
    ActionRow(
        Icons.Rounded.SystemUpdate,
        stringResource(if (newer) R.string.update_now else R.string.update),
        subtitle,
    ) { runCatching { uriHandler.openUri(APK_URL) } }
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
        Toast.makeText(context, context.getString(R.string.no_favorites), Toast.LENGTH_SHORT).show()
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
    context.startActivity(Intent.createChooser(send, context.getString(R.string.export)))
}
