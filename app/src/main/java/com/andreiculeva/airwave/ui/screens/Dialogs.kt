package com.andreiculeva.airwave.ui.screens

import androidx.compose.ui.res.pluralStringResource
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FavoriteBorder
import kotlinx.coroutines.launch
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.data.Station

@Composable
fun AddStationDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val valid = url.trim().let { it.startsWith("http://", true) || it.startsWith("https://", true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_station_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.add_station_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    url, { url = it }, label = { Text(stringResource(R.string.stream_url)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val station = AirwaveApp.graph.library.addCustomStation(name, url)
                AirwaveApp.graph.player.play(station)
                kotlinx.coroutines.MainScope().launch { runCatching { com.andreiculeva.airwave.data.Importer.fillMissingLogos() } }
                onDismiss()
            }) { Text(stringResource(R.string.add_and_play)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Which station's options sheet is open (long-press anywhere, or the menu in the player). */
object StationMenu {
    val target = kotlinx.coroutines.flow.MutableStateFlow<Station?>(null)
    fun open(station: Station) { target.value = station }
    fun close() { target.value = null }
}

/** Station options as a bottom sheet: the name is kept short, so the options always fit. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun StationOptionsSheet(station: Station, onDismiss: () -> Unit) {
    val lib = AirwaveApp.graph.library
    val favorites by lib.favorites.collectAsState()
    val isFavorite = favorites.any { it.uuid == station.uuid }
    val current = favorites.firstOrNull { it.uuid == station.uuid } ?: station
    var renaming by remember { mutableStateOf(false) }
    var changingLogo by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    if (changingLogo) { LogoDialog(current, onDismiss); return }
    if (renaming) { RenameDialog(current, onDismiss) { renaming = false }; return }

    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                com.andreiculeva.airwave.ui.components.StationArtwork(current, 52.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(current.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (current.subtitle.isNotBlank()) {
                        Text(current.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (isFavorite) {
                    OptionRow(Icons.Rounded.ArrowUpward, stringResource(R.string.move_up)) { lib.moveFavorite(station.uuid, -1); onDismiss() }
                    OptionRow(Icons.Rounded.ArrowDownward, stringResource(R.string.move_down)) { lib.moveFavorite(station.uuid, 1); onDismiss() }
                } else {
                    OptionRow(Icons.Rounded.FavoriteBorder, stringResource(R.string.add_favorite)) { lib.toggleFavorite(current); onDismiss() }
                }
                if (lib.isSaved(station.uuid)) OptionRow(Icons.Rounded.Edit, stringResource(R.string.rename)) { renaming = true }
                OptionRow(Icons.Rounded.Image, stringResource(R.string.change_logo)) { changingLogo = true }
                if (current.homepage.startsWith("http")) {
                    OptionRow(Icons.Rounded.Public, stringResource(R.string.open_website)) { runCatching { uriHandler.openUri(current.homepage) }; onDismiss() }
                }
                if (isFavorite) {
                    OptionRow(Icons.Rounded.Delete, stringResource(R.string.remove_favorite)) { lib.removeFavorite(station.uuid); onDismiss() }
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(station: Station, onDismiss: () -> Unit, onBack: () -> Unit) {
    var newName by remember { mutableStateOf(station.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                newName, { newName = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (newName.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { newName = "" }) {
                        Icon(Icons.Rounded.Clear, stringResource(R.string.clear))
                    }
                },
            )
        },
        confirmButton = {
            TextButton(enabled = newName.isNotBlank(), onClick = { AirwaveApp.graph.library.renameFavorite(station.uuid, newName); onDismiss() }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } },
    )
}

@Composable
fun OptionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun SleepTimerDialog(active: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_timer)) },
        text = {
            Column {
                listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                    Text(
                        pluralStringResource(R.plurals.minutes, m, m),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(m); onDismiss() }.padding(vertical = 14.dp),
                    )
                }
                if (active) {
                    Text(
                        stringResource(R.string.turn_off),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(0); onDismiss() }.padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Change a station's logo: pick a picture, use the website's icon, paste an image link, or reset. */
@Composable
fun LogoDialog(station: Station, onDismiss: () -> Unit) {
    val lib = AirwaveApp.graph.library
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var pasting by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val websiteIcon = com.andreiculeva.airwave.data.Logos.websiteIcon(station.homepage)

    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            val saved = com.andreiculeva.airwave.data.Logos.saveFromGallery(context, station.uuid, uri)
            working = false
            if (saved != null) { lib.setLogo(station.uuid, saved); onDismiss() }
            else android.widget.Toast.makeText(context, context.getString(R.string.picture_error), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.station_logo)) },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    com.andreiculeva.airwave.ui.components.StationArtwork(station, 96.dp, corner = 22.dp)
                }
                Spacer(Modifier.height(12.dp))
                if (pasting) {
                    OutlinedTextField(
                        link, { link = it }, label = { Text(stringResource(R.string.image_link)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OptionRow(Icons.Rounded.Image, stringResource(if (working) R.string.saving else R.string.choose_photo)) {
                        picker.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                            )
                        )
                    }
                    if (websiteIcon != null) {
                        OptionRow(Icons.Rounded.Public, stringResource(R.string.use_website_icon)) { lib.setLogo(station.uuid, websiteIcon); onDismiss() }
                    }
                    OptionRow(Icons.Rounded.Link, stringResource(R.string.paste_image_link)) { pasting = true }
                    if (lib.hasCustomLogo(station.uuid)) {
                        OptionRow(Icons.Rounded.Restore, stringResource(R.string.reset_original)) { lib.setLogo(station.uuid, null); onDismiss() }
                    }
                }
            }
        },
        confirmButton = {
            if (pasting) {
                TextButton(
                    enabled = link.trim().startsWith("http", ignoreCase = true),
                    onClick = { lib.setLogo(station.uuid, link.trim()); onDismiss() },
                ) { Text(stringResource(R.string.use_this_logo)) }
            } else TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
        dismissButton = { if (pasting) TextButton(onClick = { pasting = false }) { Text(stringResource(R.string.back)) } },
    )
}
