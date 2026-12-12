package org.noobie.app.trips

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** The charging history on the phone (files/charges.csv). See [ChargeHistory]. */
object ChargeHistoryStore {

    private val _sessions = MutableStateFlow<List<ChargeSession>>(emptyList())
    val sessions: StateFlow<List<ChargeSession>> = _sessions.asStateFlow()

    private var file: File? = null

    fun load(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "charges.csv")
        file = f
        _sessions.value = if (f.exists()) ChargeFile.parse(f.readLines()) else emptyList()
    }

    /** Saves [c] and returns its flags (empty = a normal charge). Charges under 10 minutes aren't kept. */
    fun add(c: ChargeSession): List<String> {
        val f = file ?: return emptyList()
        if (c.minutes < ChargeHistory.MIN_MINUTES || c.wheel.isEmpty()) return emptyList()
        val flags = ChargeHistory.flags(c, _sessions.value)
        val all = (_sessions.value + c).sortedBy { it.startMs }
        _sessions.value = all
        f.writeText(ChargeFile.HEADER + "\n" + all.joinToString("") { ChargeFile.row(it) + "\n" })
        return flags
    }

    /** For the trip backup zip. */
    fun backupFile(): File? = file?.takeIf { it.exists() }
}
