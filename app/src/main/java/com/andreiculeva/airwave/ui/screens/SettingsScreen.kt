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

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object Failed : UpdateState
    data class Available(val update: com.andreiculeva.airwave.data.Updater.Update) : UpdateState
    data class Downloading(val update: com.andreiculeva.airwave.data.Updater.Update, val progress: Float) : UpdateState
    data class Ready(val update: com.andreiculeva.airwave.data.Updater.Update, val apk: java.io.File) : UpdateState
}

/** Check for updates: first checks GitHub; if there is a new version it turns green and offers download and install. */
@Composable
private fun UpdateRow() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    val updater = com.andreiculeva.airwave.data.Updater

    fun check() {
        state = UpdateState.Checking
        scope.launch {
            state = try {
                updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { UpdateState.Failed }
        }
    }

    fun downloadAndInstall(update: com.andreiculeva.airwave.data.Updater.Update) {
        state = UpdateState.Downloading(update, 0f)
        scope.launch {
            state = try {
                val apk = updater.download(context, update) { p -> state = UpdateState.Downloading(update, p) }
                UpdateState.Ready(update, apk)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { UpdateState.Failed }
            (state as? UpdateState.Ready)?.let { install(context, it.apk) }
        }
    }

    when (val s = state) {
        is UpdateState.Available, is UpdateState.Downloading, is UpdateState.Ready -> {
            val update = when (s) {
                is UpdateState.Available -> s.update
                is UpdateState.Downloading -> s.update
                is UpdateState.Ready -> s.update
                else -> return
            }
            val green = androidx.compose.ui.graphics.Color(0xFF2E7D32)
            androidx.compose.material3.Surface(
                color = green.copy(alpha = 0.16f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SystemUpdate, null, tint = androidx.compose.ui.graphics.Color(0xFF43A047))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.update_now), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.update_version, BuildConfig.VERSION_NAME, update.version),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (update.notes.isNotBlank()) {
                        Spacer(Modifier.padding(top = 8.dp))
                        Text(update.notes.take(600), style = MaterialTheme.typography.bodySmall, maxLines = 10,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.padding(top = 12.dp))
                    when (s) {
                        is UpdateState.Downloading -> {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { s.progress }, color = green, modifier = Modifier.fillMaxWidth(),
                            )
                            Text(stringResource(R.string.update_downloading, (s.progress * 100).toInt()),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                        }
                        is UpdateState.Ready -> androidx.compose.material3.Button(
                            onClick = { install(context, s.apk) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = green, contentColor = androidx.compose.ui.graphics.Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.update_install)) }
                        else -> androidx.compose.material3.Button(
                            onClick = { downloadAndInstall(update) },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = green, contentColor = androidx.compose.ui.graphics.Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.update_download_install)) }
                    }
                }
            }
        }
        else -> ActionRow(
            Icons.Rounded.SystemUpdate,
            stringResource(R.string.update),
            when (s) {
                UpdateState.Checking -> stringResource(R.string.update_checking)
                UpdateState.UpToDate -> stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME)
                UpdateState.Failed -> stringResource(R.string.update_failed)
                else -> stringResource(R.string.update_installed_version, BuildConfig.VERSION_NAME)
            },
        ) { if (state != UpdateState.Checking) check() }
    }
}

/** Opens the system installer; the first time, Android asks to allow Airwave to install apps. */
private fun install(context: android.content.Context, apk: java.io.File) {
    val updater = com.andreiculeva.airwave.data.Updater
    if (!updater.canInstall(context)) {
        Toast.makeText(context, R.string.update_allow, Toast.LENGTH_LONG).show()
        updater.openInstallPermission(context)
    } else {
        updater.install(context, apk)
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
