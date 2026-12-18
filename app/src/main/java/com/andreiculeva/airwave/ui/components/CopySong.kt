package com.andreiculeva.airwave.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import com.andreiculeva.airwave.R

/** Copies the song name to the clipboard (Android 13+ shows its own confirmation). */
fun copySong(context: Context, song: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.song_copied), song))
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.song_copied, Toast.LENGTH_SHORT).show()
}
