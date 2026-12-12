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

    /**
     * Every saved trip's route, in pieces (split at GPS gaps), lightened for drawing them all at
     * once on the Map tab. Each wheel's trips can be picked out by [wheel] (null = all).
     */
    fun allRoutePieces(context: Context, wheel: String? = null): List<List<Pair<Double, Double>>> =
        list(context)
            .filter { wheel == null || it.wheel == wheel }
            .flatMap { TripStats.routePieces(points(it.file), minSpacingM = 15.0) }

    /**
     * Backs up every trip into one zip file and opens the share sheet (save it to Drive,
     * email it to yourself, copy it to a computer...). No account or server.
     * The zip also holds wheels.csv: which wheel you picked for older trips.
     * Returns false if there's nothing to back up.
     */
    fun backupAll(context: Context): Boolean {
        val trips = (dir(context).listFiles { f -> f.name.endsWith(".csv") } ?: emptyArray())
            .filter { it.name != TripRecorder.state.value.fileName }
            .sortedBy { it.name }
        if (trips.isEmpty()) return false
        val exports = File(context.cacheDir, "exports").apply { mkdirs() }
        exports.listFiles { f -> f.name.startsWith("noobie-trips-") }?.forEach { it.delete() }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val zip = File(exports, "noobie-trips-$stamp.zip")
        java.util.zip.ZipOutputStream(zip.outputStream().buffered()).use { out ->
            trips.forEach { f ->
                out.putNextEntry(java.util.zip.ZipEntry("trips/" + f.name))
                f.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
            val picked = trips.mapNotNull { f -> SettingsStore.tripWheel(f.name).takeIf { it.isNotEmpty() }?.let { f.name to it } }
            if (picked.isNotEmpty()) {
                out.putNextEntry(java.util.zip.ZipEntry("wheels.csv"))
                out.write(("trip,wheel\n" + picked.joinToString("") { "${it.first},${it.second}\n" }).toByteArray())
                out.closeEntry()
            }
            HazardStore.backupFile(context)?.let { h ->
                out.putNextEntry(java.util.zip.ZipEntry("hazards.csv"))
                h.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
            ChargeHistoryStore.backupFile()?.let { c ->
                out.putNextEntry(java.util.zip.ZipEntry("charges.csv"))
                c.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
            MaintenanceStore.backupFile(context)?.let { m ->
                out.putNextEntry(java.util.zip.ZipEntry("maintenance.csv"))
                m.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        share(context, zip, "application/zip")
        return true
    }

    /** Opens Android's share sheet for the trip as CSV. */
    fun shareCsv(context: Context, file: File) {
        share(context, file, "text/csv")
    }

    /** Builds a GPX file from the trip and opens the share sheet. */
    fun shareGpx(context: Context, file: File) {
        val exports = File(context.cacheDir, "exports").apply { mkdirs() }
        val gpx = File(exports, file.nameWithoutExtension + ".gpx")
        gpx.writeText(TripFile.toGpx(points(file), "Noobie " + file.nameWithoutExtension))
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
