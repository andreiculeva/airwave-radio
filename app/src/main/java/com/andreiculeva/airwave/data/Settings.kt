package com.andreiculeva.airwave.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString("theme", ThemeMode.SYSTEM.name)!!) }.getOrDefault(ThemeMode.SYSTEM)
    )
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()
    fun setTheme(mode: ThemeMode) { _theme.value = mode; prefs.edit().putString("theme", mode.name).apply() }

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamic_color", true))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()
    fun setDynamicColor(on: Boolean) { _dynamicColor.value = on; prefs.edit().putBoolean("dynamic_color", on).apply() }

    /** Start playing automatically when Android Auto connects (if radio was playing when the car was switched off). */
    private val _autoPlayInCar = MutableStateFlow(prefs.getBoolean("auto_play_car", true))
    val autoPlayInCar: StateFlow<Boolean> = _autoPlayInCar.asStateFlow()
    fun setAutoPlayInCar(on: Boolean) { _autoPlayInCar.value = on; prefs.edit().putBoolean("auto_play_car", on).apply() }

    /** Start the last station when the app is opened. */
    private val _resumeOnLaunch = MutableStateFlow(prefs.getBoolean("resume_on_launch", false))
    val resumeOnLaunch: StateFlow<Boolean> = _resumeOnLaunch.asStateFlow()
    fun setResumeOnLaunch(on: Boolean) { _resumeOnLaunch.value = on; prefs.edit().putBoolean("resume_on_launch", on).apply() }

    /**
     * True while the listener "wants" radio: set when playback starts, cleared only when the
     * user stops it (or another app takes over audio). A car/Bluetooth disconnect keeps it set,
     * so the next Android Auto connection can continue where it left off.
     */
    var resumeIntent: Boolean
        get() = prefs.getBoolean("resume_intent", false)
        set(value) { prefs.edit().putBoolean("resume_intent", value).apply() }

    /** Seconds of audio to collect before playing (plays slightly behind live; rides out weak signal). 0 = off. */
    private val _bufferSeconds = MutableStateFlow(prefs.getInt("buffer_seconds", 0))
    val bufferSeconds: StateFlow<Int> = _bufferSeconds.asStateFlow()
    fun setBufferSeconds(s: Int) { _bufferSeconds.value = s; prefs.edit().putInt("buffer_seconds", s).apply() }

    var recentSearches: List<String>
        get() = prefs.getString("recent_searches", "")!!.split('\n').filter { it.isNotBlank() }
        set(value) { prefs.edit().putString("recent_searches", value.take(8).joinToString("\n")).apply() }
}
