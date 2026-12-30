package com.offlinemaps.phone.traffic

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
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
    fun resolveTileUrlTemplate(): String? = when (providerMode) {
        TrafficProviderMode.LOCAL_ONLY -> null
        TrafficProviderMode.TOMTOM_FREE_KEY -> {
            val key = tomTomApiKey.trim()
            if (key.isEmpty()) null
            else "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?key=$key&thickness=6"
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

    companion object {
        private const val PREFS_NAME = "traffic_prefs"
        private const val KEY_ENABLED = "traffic_enabled"
        private const val KEY_MODE = "traffic_mode"
        private const val KEY_TOMTOM = "traffic_tomtom_key"
        private const val KEY_CUSTOM_URL = "traffic_custom_url"
    }
}
