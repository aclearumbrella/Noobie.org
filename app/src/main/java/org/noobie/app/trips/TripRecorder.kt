package org.noobie.app.trips

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the current trip: one CSV row per second, written straight to the phone's storage
 * (flushed every row, so a crash or dead battery loses at most one second).
 */
object TripRecorder {

    data class State(
        val recording: Boolean = false,
        val startMs: Long = 0,
        val summary: TripSummary = TripSummary(),
        val fileName: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Route so far as (lat, lon) pairs, for the live map. */
    private val _route = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())
    val route: StateFlow<List<Pair<Double, Double>>> = _route.asStateFlow()

    private var writer: BufferedWriter? = null
    private var file: File? = null
    private var accumulator = TripAccumulator()
    private val routeList = ArrayList<Pair<Double, Double>>()

    fun start(dir: File, now: Long) {
        if (_state.value.recording) return
        dir.mkdirs()
        val name = "trip_" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(now)) + ".csv"
        val f = File(dir, name)
        writer = f.bufferedWriter().also {
            it.write(TripFile.HEADER)
            it.newLine()
            it.flush()
        }
        file = f
        accumulator = TripAccumulator()
        routeList.clear()
        _route.value = emptyList()
        _state.value = State(recording = true, startMs = now, fileName = name)
    }

    fun record(p: TripPoint) {
        val w = writer ?: return
        w.write(TripFile.row(p))
        w.newLine()
        w.flush()
        if (accumulator.add(p) && p.lat != null && p.lon != null) {
            routeList.add(p.lat to p.lon)
            _route.value = ArrayList(routeList)
        }
        _state.value = _state.value.copy(summary = accumulator.summary())
    }

    /** Stops and returns the summary. Trips shorter than 10 seconds are thrown away. */
    fun stop(): TripSummary? {
        if (!_state.value.recording) return null
        val summary = accumulator.summary()
        writer?.close()
        writer = null
        val f = file
        file = null
        _state.value = State()
        if (summary.points < 10) {
            f?.delete()
            return null
        }
        return summary
    }
}
