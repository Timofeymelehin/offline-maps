package com.offlinemaps.phone.map

import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.TileFormat
import org.maplibre.android.maps.Style

enum class MapLayerStyle(val labelRu: String) {
    SCHEME("Схема"),
    NIGHT("Ночь"),
    SATELLITE("Спутник"),
    TOPO("Топо")
}

object MapStyleFactory {
    private const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

    fun buildStyleBuilder(layerStyle: MapLayerStyle, region: OfflineRegion?): Style.Builder = when (layerStyle) {
        MapLayerStyle.NIGHT -> Style.Builder().fromUri(OPENFREEMAP_DARK_STYLE_URL)
        MapLayerStyle.SATELLITE -> Style.Builder().fromJson(buildSatelliteStyleJson())
        MapLayerStyle.TOPO -> Style.Builder().fromJson(buildTopoStyleJson())
        MapLayerStyle.SCHEME -> when {
            region?.format == TileFormat.MBTILES && !region.localPath.isNullOrBlank() ->
                Style.Builder().fromJson(buildOfflineMbtilesStyleJson(region.localPath!!))
            region?.format == TileFormat.MAPLIBRE_OFFLINE && !region.styleUrl.isNullOrBlank() ->
                Style.Builder().fromUri(region.styleUrl!!)
            else ->
                Style.Builder().fromUri(MapLibreAreaDownloader.DEFAULT_STYLE_URL)
        }
    }

    /**
     * Esri World Imagery uses `{z}/{y}/{x}` tile order (verified HTTP 200).
     */
    private fun buildSatelliteStyleJson(): String = """
        {
          "version": 8,
          "name": "SatelliteEsri",
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "sources": {
            "esri-sat": {
              "type": "raster",
              "tiles": ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"],
              "tileSize": 256,
              "maxzoom": 19
            }
          },
          "layers": [
            {
              "id": "background",
              "type": "background",
              "paint": { "background-color": "#0e1512" }
            },
            {
              "id": "esri-sat-layer",
              "type": "raster",
              "source": "esri-sat",
              "minzoom": 0,
              "maxzoom": 20
            }
          ]
        }
    """.trimIndent()

    private fun buildTopoStyleJson(): String = """
        {
          "version": 8,
          "name": "OpenTopoMap",
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "sources": {
            "opentopo": {
              "type": "raster",
              "tiles": ["https://tile.opentopomap.org/{z}/{x}/{y}.png"],
              "tileSize": 256,
              "maxzoom": 17
            }
          },
          "layers": [
            {
              "id": "background",
              "type": "background",
              "paint": { "background-color": "#e8ece2" }
            },
            {
              "id": "opentopo-layer",
              "type": "raster",
              "source": "opentopo",
              "minzoom": 0,
              "maxzoom": 20
            }
          ]
        }
    """.trimIndent()

    private fun buildOfflineMbtilesStyleJson(localPath: String): String = """
        {
          "version": 8,
          "name": "OfflineMapsBase",
          "sources": {
            "offline-tiles": {
              "type": "vector",
              "url": "mbtiles://$localPath"
            }
          },
          "layers": [
            {
              "id": "background",
              "type": "background",
              "paint": { "background-color": "#162019" }
            }
          ]
        }
    """.trimIndent()
}
