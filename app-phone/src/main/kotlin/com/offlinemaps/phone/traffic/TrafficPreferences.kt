package com.offlinemaps.phone.traffic

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

enum class TrafficProviderMode {
    /** Offline/local mode: user-placed traffic jam, accident, and roadwork markers. */
    LOCAL_ONLY,

    /** Live traffic flow raster overlay from TomTom Traffic API (free tier API key). */
    TOMTOM_FREE_KEY,

    /** Live traffic overlay from any custom XYZ raster tile server ({z}/{x}/{y}). */
    CUSTOM_XYZ_URL
}

data class TrafficConfig(
    val isEnabled: Boolean = false,
    val providerMode: TrafficProviderMode = TrafficProviderMode.LOCAL_ONLY,
    val tomTomApiKey: String = "",
    val customTileUrl: String = ""
) {
    fun resolveTileUrlTemplate(isNightMap: Boolean = false): String? = when (providerMode) {
        TrafficProviderMode.LOCAL_ONLY -> null
        TrafficProviderMode.TOMTOM_FREE_KEY -> {
            val key = tomTomApiKey.trim()
            if (key.isEmpty()) null
            else {
                val style = if (isNightMap) "relative0-dark" else "relative0"
                "https://api.tomtom.com/traffic/map/4/tile/flow/$style/{z}/{x}/{y}.png?key=$key&thickness=8&tileSize=256"
            }
        }
        TrafficProviderMode.CUSTOM_XYZ_URL -> {
            val url = customTileUrl.trim()
            if (url.startsWith("http") && url.contains("{z}") && url.contains("{x}") && url.contains("{y}")) {
                url
            } else {
                null
            }
        }
    }

    fun resolveIncidentTileUrlTemplate(): String? = when (providerMode) {
        TrafficProviderMode.TOMTOM_FREE_KEY -> {
            val key = tomTomApiKey.trim()
            if (key.isEmpty()) null
            else "https://api.tomtom.com/traffic/map/4/tile/incidents/s3/{z}/{x}/{y}.png?key=$key"
        }
        else -> null
    }
}

@Singleton
class TrafficPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): TrafficConfig {
        val modeName = prefs.getString(KEY_MODE, TrafficProviderMode.LOCAL_ONLY.name)
        val mode = runCatching { TrafficProviderMode.valueOf(modeName.orEmpty()) }
            .getOrDefault(TrafficProviderMode.LOCAL_ONLY)
        return TrafficConfig(
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            providerMode = mode,
            tomTomApiKey = prefs.getString(KEY_TOMTOM, "").orEmpty(),
            customTileUrl = prefs.getString(KEY_CUSTOM_URL, "").orEmpty()
        )
    }

    fun save(config: TrafficConfig) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, config.isEnabled)
            .putString(KEY_MODE, config.providerMode.name)
            .putString(KEY_TOMTOM, config.tomTomApiKey.trim())
            .putString(KEY_CUSTOM_URL, config.customTileUrl.trim())
            .apply()
    }

    suspend fun validateTomTomKey(rawKey: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Введите API-ключ TomTom"))
        }
        var connection: HttpURLConnection? = null
        try {
            val url = "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/12/2548/1271.png?key=$cleanKey&thickness=8&tileSize=256"
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", "OfflineMapsAndroid/1.0")
            }
            val code = connection.responseCode
            when (code) {
                in 200..299 -> Result.success(Unit)
                401, 403 -> Result.failure(IllegalArgumentException("Неверный ключ TomTom (HTTP $code)"))
                else -> Result.failure(IllegalStateException("Ошибка TomTom (HTTP $code)"))
            }
        } catch (_: Throwable) {
            Result.failure(IllegalStateException("Нет сети или сервер недоступен"))
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val PREFS_NAME = "traffic_prefs"
        private const val KEY_ENABLED = "traffic_enabled"
        private const val KEY_MODE = "traffic_mode"
        private const val KEY_TOMTOM = "traffic_tomtom_key"
        private const val KEY_CUSTOM_URL = "traffic_custom_url"
    }
}
