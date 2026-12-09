package org.noobie.app.trips

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** The maintenance diary on the phone (files/maintenance.csv) and its reminder settings. See [Maintenance]. */
object MaintenanceStore {

    private val _entries = MutableStateFlow<List<MaintEntry>>(emptyList())
    val entries: StateFlow<List<MaintEntry>> = _entries.asStateFlow()

    private val _intervals = MutableStateFlow(Maintenance.DEFAULTS)
    val intervals: StateFlow<Map<MaintKind, MaintInterval>> = _intervals.asStateFlow()

    private var loaded = false
    private lateinit var prefs: SharedPreferences

    private fun file(context: Context) = File(context.filesDir, "maintenance.csv")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences("noobie_maintenance", Context.MODE_PRIVATE)
        val f = file(context)
        _entries.value = if (f.exists()) MaintFile.parse(f.readLines()) else emptyList()
        _intervals.value = MaintKind.entries.associateWith { k ->
            val d = Maintenance.DEFAULTS[k] ?: MaintInterval()
            MaintInterval(
                days = prefs.getInt("days|${k.name}", d.days),
                km = prefs.getFloat("km|${k.name}", d.km.toFloat()).toDouble(),
            )
        }
    }

    private fun save(context: Context, list: List<MaintEntry>) {
        val sorted = list.sortedBy { it.timeMs }
        _entries.value = sorted
        file(context).writeText(MaintFile.HEADER + "\n" + sorted.joinToString("") { MaintFile.row(it) + "\n" })
    }

    fun add(context: Context, e: MaintEntry) {
        load(context)
        save(context, _entries.value + e)
    }

    fun delete(context: Context, e: MaintEntry) {
        load(context)
        save(context, _entries.value.filterNot { it == e })
    }

    fun setInterval(context: Context, kind: MaintKind, every: MaintInterval) {
        load(context)
        prefs.edit().putInt("days|${kind.name}", every.days).putFloat("km|${kind.name}", every.km.toFloat()).apply()
        _intervals.value = _intervals.value + (kind to every)
    }

    fun due(context: Context, wheel: String, odoKm: Double?, nowMs: Long = System.currentTimeMillis()): List<MaintDue> {
        load(context)
        return Maintenance.due(_entries.value, wheel, _intervals.value, nowMs, odoKm)
    }

    /** For the trip backup zip. */
    fun backupFile(context: Context): File? = file(context).takeIf { it.exists() }
}
