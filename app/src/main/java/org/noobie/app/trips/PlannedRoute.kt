package org.noobie.app.trips

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * One planned route at a time, loaded from a GPX file the rider picks. Kept on the phone
 * (files/planned_route.gpx) until cleared, and drawn on the map under your live route.
 */
object PlannedRoute {

    private val _route = MutableStateFlow<GpxRoute?>(null)
    val route: StateFlow<GpxRoute?> = _route.asStateFlow()
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "planned_route.gpx")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val f = file(context)
        if (f.exists()) _route.value = Gpx.parse(f.readText())
    }

    /** Reads a GPX file the rider picked. Returns an error message, or null when it worked. */
    fun import(context: Context, uri: Uri): String? {
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // GPX files are text; 20 MB is far more than any ride needs.
                val bytes = input.readBytes()
                if (bytes.size > 20_000_000) return "That file is too big for a route."
                String(bytes, Charsets.UTF_8)
            } ?: return "Couldn't open that file."
        } catch (_: Exception) {
            return "Couldn't read that file."
        }
        val fileName = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Route"
        val route = Gpx.parse(text, fileName) ?: return "No route found in that file. Is it a .gpx file?"
        file(context).writeText(text)
        loaded = true
        _route.value = route
        return null
    }

    fun clear(context: Context) {
        file(context).delete()
        loaded = true
        _route.value = null
    }
}
