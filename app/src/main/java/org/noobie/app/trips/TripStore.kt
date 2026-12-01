package org.noobie.app.trips

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Saved trips on the phone: listing, reading, deleting and sharing. */
object TripStore {

    fun dir(context: Context): File = File(context.filesDir, "trips")

    data class SavedTrip(val file: File, val summary: TripSummary)

    /** Newest first. Skips the trip being recorded right now. */
    fun list(context: Context): List<SavedTrip> {
        val recordingName = TripRecorder.state.value.fileName
        return (dir(context).listFiles { f -> f.name.endsWith(".csv") } ?: emptyArray())
            .filter { it.name != recordingName }
            .sortedByDescending { it.name }
            .map { SavedTrip(it, TripFile.summarize(TripFile.parse(it.readLines()))) }
    }

    fun points(file: File): List<TripPoint> = TripFile.parse(file.readLines())

    fun delete(file: File) {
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
