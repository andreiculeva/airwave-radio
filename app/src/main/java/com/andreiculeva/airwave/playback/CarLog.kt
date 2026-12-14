package com.andreiculeva.airwave.playback

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Recent requests from Android Auto and other media controllers, shown in Settings for troubleshooting. */
object CarLog {
    private const val MAX = 80
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(message: String) {
        lines.addLast("${time.format(Date())}  $message")
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    fun shortPkg(pkg: String): String = when (pkg) {
        "com.google.android.projection.gearhead" -> "Android Auto"
        "com.android.systemui" -> "System UI"
        else -> pkg
    }
}
