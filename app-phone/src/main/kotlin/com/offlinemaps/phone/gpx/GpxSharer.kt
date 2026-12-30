package com.offlinemaps.phone.gpx

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Saves exported GPX XML into app-private filesDir/updates/ and opens Android's share sheet.
 */
object GpxSharer {
    fun shareGpx(context: Context, trackName: String, gpxXml: String): Result<Unit> = runCatching {
        val dir = File(context.filesDir, "updates").apply { mkdirs() }
        val safeName = trackName.lowercase().replace(Regex("[^a-z0-9а-яё_-]"), "_")
            .trim('_')
            .ifBlank { "track" }
        val file = File(dir, "$safeName.gpx")
        file.writeText(gpxXml, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/gpx+xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "GPX трек: $trackName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Поделиться GPX")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
