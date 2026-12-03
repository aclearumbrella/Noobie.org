package org.noobie.app.trips

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.noobie.app.alerts.SettingsStore
import java.io.File

/** Saved trips on the phone: listing, reading, deleting and sharing. */
object TripStore {

    fun dir(context: Context): File = File(context.filesDir, "trips")

    /**
     * [wheel] is the wheel saved in the trip file, or for older trips the wheel the rider
     * picked afterwards; empty if nobody knows. [wheelSetByRider] is true in the second case.
     */
    data class SavedTrip(val file: File, val summary: TripSummary, val wheel: String, val wheelSetByRider: Boolean)

    /** Newest first. Skips the trip being recorded right now. */
    fun list(context: Context): List<SavedTrip> {
        val recordingName = TripRecorder.state.value.fileName
        return (dir(context).listFiles { f -> f.name.endsWith(".csv") } ?: emptyArray())
            .filter { it.name != recordingName }
            .sortedByDescending { it.name }
            .map { f ->
                val s = TripFile.summarize(TripFile.parse(f.readLines()))
                val picked = if (s.wheelName.isEmpty()) SettingsStore.tripWheel(f.name) else ""
                SavedTrip(f, s, s.wheelName.ifEmpty { picked }, picked.isNotEmpty())
            }
    }

    fun points(file: File): List<TripPoint> = TripFile.parse(file.readLines())

    fun delete(file: File) {
        SettingsStore.forgetTrip(file.name)
        file.delete()
    }

    /** Opens Android's share sheet for the trip as CSV. */
    fun shareCsv(context: Context, file: File) {
        share(context, file, "text/csv")
    }

    /** Builds a GPX file from the trip and opens the share sheet. */
    fun shareGpx(context: Context, file: File) {
        val exports = File(context.cacheDir, "exports").apply { mkdirs() }
        val gpx = File(exports, file.nameWithoutExtension + ".gpx")
        gpx.writeText(TripFile.toGpx(points(file), "Noobie.org " + file.nameWithoutExtension))
        share(context, gpx, "application/gpx+xml")
    }

    private fun share(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Share ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
