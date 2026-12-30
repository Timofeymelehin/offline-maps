package com.offlinemaps.phone

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import org.maplibre.android.MapLibre

@HiltAndroidApp
class OfflineMapsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize MapLibre Native without any online API token or telemetry endpoint.
        MapLibre.getInstance(this)
    }
}
