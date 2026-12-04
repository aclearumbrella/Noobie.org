package org.noobie.app.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.wheel.WheelData
import kotlin.math.abs

/**
 * Anti-theft guard. Leave the wheel switched on and connected, turn Guard on, and keep your phone
 * within Bluetooth range (about 10-30 m). If the wheel moves, its motor is pushed hard, or the
 * connection drops (someone switched it off or carried it away), the phone sounds a loud alarm,
 * says what happened, and the Noobie Stick flashes and beeps.
 * Turn it off in Noobie (Ride screen) or with any button on the Noobie Stick.
 *
 * Noobie only listens to the wheel; it can't lock it.
 */
object Guard {

    enum class Phase { OFF, ARMED, ALARM }

    data class State(val phase: Phase = Phase.OFF, val reason: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private lateinit var appContext: Context
    private var lostSinceMs: Long? = null
    private var player: MediaPlayer? = null
    private var savedAlarmVolume: Int? = null

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    /** Stick packet byte 15: 0 off, 1 armed, 2 alarm. */
    fun stickCode(): Int = when (_state.value.phase) {
        Phase.OFF -> 0
        Phase.ARMED -> 1
        Phase.ALARM -> 2
    }

    /** Returns a message to show if the guard can't be turned on. */
    fun arm(data: WheelData?, live: Boolean): String? {
        if (data == null || !live) return "Connect your wheel first (it must stay switched on)."
        if (abs(data.speedKmh) >= MOVE_KMH) return "Stop the wheel first."
        lostSinceMs = null
        _state.value = State(Phase.ARMED)
        Voice.speak("Guard on.")
        return null
    }

    fun disarm() {
        val was = _state.value.phase
        stopAlarm()
        _state.value = State()
        lostSinceMs = null
        if (was != Phase.OFF) Voice.speak("Guard off.")
    }

    /** Call about once a second from the ride service. */
    fun update(nowMs: Long, data: WheelData?, live: Boolean) {
        if (_state.value.phase != Phase.ARMED) return
        if (data == null || !live) {
            val since = lostSinceMs ?: nowMs.also { lostSinceMs = it }
            if (nowMs - since >= LOST_MS) alarm("Wheel connection lost. Someone may have switched it off or moved it.")
            return
        }
        lostSinceMs = null
        when {
            abs(data.speedKmh) >= MOVE_KMH -> alarm("Your wheel is moving!")
            abs(data.currentA) >= PUSH_CURRENT_A -> alarm("Someone is handling your wheel!")
        }
    }

    private fun alarm(reason: String) {
        _state.value = State(Phase.ALARM, reason)
        Voice.speak("Alarm. $reason", urgent = true)
        startAlarmSound()
    }

    private fun startAlarmSound() {
        if (player != null || !::appContext.isInitialized) return
        try {
            val audio = appContext.getSystemService(AudioManager::class.java)
            if (audio != null) {
                savedAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(appContext, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) {
            player = null
        }
    }

    private fun stopAlarm() {
        try {
            player?.stop()
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        val v = savedAlarmVolume ?: return
        savedAlarmVolume = null
        try {
            appContext.getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, v, 0)
        } catch (_: Exception) {
        }
    }

    /** Moving at this speed (km/h) sets off the alarm. */
    private const val MOVE_KMH = 3.0
    /** The motor pushing this hard while parked (someone rocking or lifting it) sets it off. */
    private const val PUSH_CURRENT_A = 5.0
    /** No data for this long (ms) while guarded sets it off. */
    private const val LOST_MS = 8_000L
}
