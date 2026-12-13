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

@Composable
fun FavoriteOptionsDialog(station: Station, onDismiss: () -> Unit) {
    val lib = AirwaveApp.graph.library
    var renaming by remember { mutableStateOf(false) }
    var changingLogo by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf(station.name) }
    val uriHandler = LocalUriHandler.current
    if (changingLogo) {
        LogoDialog(station, onDismiss)
        return
    }
    if (renaming) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.rename)) },
            text = { OutlinedTextField(newName, { newName = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { lib.renameFavorite(station.uuid, newName); onDismiss() }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.back)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(station.name) },
        text = {
            Column {
                OptionRow(Icons.Rounded.ArrowUpward, stringResource(R.string.move_up)) { lib.moveFavorite(station.uuid, -1); onDismiss() }
                OptionRow(Icons.Rounded.ArrowDownward, stringResource(R.string.move_down)) { lib.moveFavorite(station.uuid, 1); onDismiss() }
                OptionRow(Icons.Rounded.Edit, stringResource(R.string.rename)) { renaming = true }
                OptionRow(Icons.Rounded.Image, stringResource(R.string.change_logo)) { changingLogo = true }
                if (station.homepage.startsWith("http")) {
                    OptionRow(Icons.Rounded.Public, stringResource(R.string.open_website)) { runCatching { uriHandler.openUri(station.homepage) }; onDismiss() }
                }
                OptionRow(Icons.Rounded.Delete, stringResource(R.string.remove_favorite)) { lib.removeFavorite(station.uuid); onDismiss() }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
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
