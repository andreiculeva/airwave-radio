package com.andreiculeva.airwave

import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import com.andreiculeva.airwave.data.StationSearch
import com.andreiculeva.airwave.data.StationIndex
import android.app.Application
import android.content.Context
import android.telephony.TelephonyManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import com.andreiculeva.airwave.data.LibraryRepository
import com.andreiculeva.airwave.data.RadioBrowserApi
import com.andreiculeva.airwave.data.Settings
import com.andreiculeva.airwave.playback.PlayerConnection
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

class AirwaveApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        // keep the local station index (for typo-tolerant search) up to date
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { graph.stationIndex.refreshIfNeeded(graph.api.serverHosts()) }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(graph.apiClient)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()

    companion object {
        lateinit var graph: AppGraph
            private set
    }
}

/** Tiny manual dependency container. */
class AppGraph(val context: Context) {
    val userAgent = "Airwave/${BuildConfig.VERSION_NAME} (Android radio)"

    val apiClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Streams never end, so no read timeout on the whole call — only on individual reads. */
    val streamClient: OkHttpClient = apiClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val api = RadioBrowserApi(apiClient, userAgent)
    val library = LibraryRepository(context)
    val settings = Settings(context)
    val player by lazy { PlayerConnection(context) }
    val stationIndex = StationIndex(context, apiClient, userAgent)
    val search by lazy { StationSearch(api, stationIndex, library) { countryCode } }

    /** ISO country code of the network/SIM, falling back to the phone's locale. */
    val countryCode: String by lazy {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        listOf(tm?.networkCountryIso, tm?.simCountryIso, Locale.getDefault().country)
            .firstOrNull { !it.isNullOrBlank() && it.length == 2 }
            ?.uppercase() ?: "US"
    }

    val countryName: String by lazy {
        Locale("", countryCode).getDisplayCountry(Locale.getDefault()).ifBlank { countryCode }
    }
}
