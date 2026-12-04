package org.noobie.app.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.ble.WheelLink
import org.noobie.app.trips.LocationTracker
import org.noobie.app.wheel.Units

/**
 * Emergency button. Started from the Noobie Stick (hold both buttons 3 s).
 *
 * 1. Countdown of 10 s, spoken. Any stick button (or Cancel on the phone) stops it.
 * 2. Texts your emergency contact your location (map link) and wheel status.
 * 3. Phones them.
 *
 * Android does not let ordinary apps dial 911 by themselves, so Noobie contacts a person
 * you chose. It is an extra, not a replacement for calling 911 or your phone's own SOS.
 */
object Sos {

    enum class Phase { IDLE, COUNTDOWN, SENT, FAILED, CANCELLED }

    data class State(val phase: Phase = Phase.IDLE, val secondsLeft: Int = 0, val message: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private lateinit var appContext: Context
    private val handler = Handler(Looper.getMainLooper())
    private var freshFix: Location? = null
    private var fixSignal: CancellationSignal? = null

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    /** Value sent to the stick (packet byte 14): 0 none, 1-10 countdown, 200 sent, 201 cancelled, 202 failed. */
    fun stickCode(): Int {
        val s = _state.value
        return when (s.phase) {
            Phase.IDLE -> 0
            Phase.COUNTDOWN -> s.secondsLeft.coerceIn(1, 10)
            Phase.SENT -> 200
            Phase.CANCELLED -> 201
            Phase.FAILED -> 202
        }
    }

    // ================= Countdown =================

    fun start(context: Context) {
        init(context)
        if (_state.value.phase == Phase.COUNTDOWN || _state.value.phase == Phase.SENT) return
        val name = SettingsStore.sosName()
        if (!SosText.looksLikeNumber(SettingsStore.sosNumber())) {
            fail("No emergency contact set. Add one in Noobie, Wheel tab.")
            return
        }
        handler.removeCallbacksAndMessages(null)
        _state.value = State(Phase.COUNTDOWN, SosText.COUNTDOWN_SECONDS)
        Voice.speak(SosText.countdownStart(name), urgent = true)
        requestFreshFix()
        handler.postDelayed(tick, 1000)
    }

    fun cancel() {
        if (_state.value.phase != Phase.COUNTDOWN) return
        handler.removeCallbacks(tick)
        fixSignal?.cancel()
        _state.value = State(Phase.CANCELLED, message = "Emergency cancelled.")
        Voice.speak("Emergency cancelled.", urgent = true)
        handler.postDelayed({ reset() }, 5_000)
    }

    private fun reset() {
        _state.value = State()
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = _state.value
            if (s.phase != Phase.COUNTDOWN) return
            val left = s.secondsLeft - 1
            if (left <= 0) {
                fire()
                return
            }
            _state.value = s.copy(secondsLeft = left)
            if (left == 5) Voice.speak("5 seconds.", urgent = true)
            handler.postDelayed(this, 1000)
        }
    }

    private fun fail(why: String) {
        _state.value = State(Phase.FAILED, message = why)
        Voice.speak(why, urgent = true)
        handler.postDelayed({ reset() }, 15_000)
    }

    // ================= Sending =================

    private fun fire() {
        val number = SosText.cleanNumber(SettingsStore.sosNumber())
        val name = SettingsStore.sosName()
        val text = SosText.message(
            where = bestLocation(),
            wheelName = WheelLink.wheelData.value?.wheelName,
            speedText = WheelLink.wheelData.value?.let {
                val m = SettingsStore.settings.value.metric
                "${Units.wholeSpeed(it.speedKmh, m)} ${Units.speedUnit(m)}"
            },
            battery = WheelLink.wheelData.value?.takeIf { it.voltageKnown }?.batteryPercent,
            nowMs = System.currentTimeMillis(),
        )
        val who = name.ifBlank { "your contact" }
        // From here on it can't be cancelled: the stick shows SOS SENT.
        _state.value = State(Phase.SENT, message = "Sending the emergency text…")
        Voice.speak("Sending emergency text.", urgent = true)
        // Text first, and only start the call once the phone says the text went out (or after
        // 20 s): starting a call straight away can stop the text on some phones and networks.
        val handedOver = sendText(number, text) { ok ->
            lastTextOk = ok
            finishWithCall(number, who, if (ok) "Text sent." else "The text didn't go through.")
        }
        if (!handedOver) {
            lastTextOk = false
            val why = if (!granted(appContext, Manifest.permission.SEND_SMS))
                "Android blocked the text. In Noobie's App info, allow restricted settings, then SMS."
            else "Couldn't send the text."
            finishWithCall(number, who, why)
        }
    }

    /** Result of the last emergency text: true sent, false failed, null not tried. Shown on the Wheel tab. */
    @Volatile var lastTextOk: Boolean? = null
        private set

    private fun finishWithCall(number: String, who: String, textResult: String) {
        val called = call(number)
        when {
            called -> done("$textResult Calling $who.")
            lastTextOk == true -> done("$textResult Noobie couldn't start the call. Allow Phone for Noobie.")
            else -> fail("$textResult Noobie couldn't call either. Call for help yourself.")
        }
    }

    private fun done(what: String) {
        _state.value = State(Phase.SENT, message = what)
        Voice.speak(what, urgent = true)
        handler.postDelayed({ reset() }, 60_000)
    }

    fun hasPermissions(context: Context): Boolean =
        granted(context, Manifest.permission.SEND_SMS) && granted(context, Manifest.permission.CALL_PHONE)

    private fun granted(context: Context, p: String) =
        ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context): SmsManager? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java)
        else SmsManager.getDefault()

    /**
     * Sends a (possibly long) text. Returns false if it couldn't even be handed to the phone.
     * [onResult] is called once (on the main thread) with true when every part was sent, false if
     * any part failed, or after 20 s with whatever is known by then.
     */
    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    fun sendText(number: String, text: String, onResult: ((Boolean) -> Unit)? = null): Boolean {
        if (!granted(appContext, Manifest.permission.SEND_SMS)) return false
        return try {
            val sms = smsManager(appContext) ?: return false
            val parts = sms.divideMessage(text)
            val action = "org.noobie.app.SOS_SENT." + System.nanoTime()
            var waiting = parts.size
            var allOk = true
            var finished = false
            lateinit var receiver: android.content.BroadcastReceiver
            fun finish(ok: Boolean) {
                if (finished) return
                finished = true
                try { appContext.unregisterReceiver(receiver) } catch (_: Exception) {}
                onResult?.invoke(ok)
            }
            receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, i: android.content.Intent) {
                    if (resultCode != android.app.Activity.RESULT_OK) allOk = false
                    waiting--
                    if (waiting <= 0) finish(allOk)
                }
            }
            val filter = android.content.IntentFilter(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(receiver, filter)
            }
            val sent = ArrayList<android.app.PendingIntent>()
            parts.forEachIndexed { n, _ ->
                sent.add(
                    android.app.PendingIntent.getBroadcast(
                        appContext, n, android.content.Intent(action).setPackage(appContext.packageName),
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )
                )
            }
            if (parts.size == 1) sms.sendTextMessage(number, null, text, sent[0], null)
            else sms.sendMultipartTextMessage(number, null, parts, sent, null)
            handler.postDelayed({ finish(allOk && waiting <= 0) }, 20_000)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun canText(context: Context) = granted(context, Manifest.permission.SEND_SMS)
    fun canCall(context: Context) = granted(context, Manifest.permission.CALL_PHONE)

    /** The test button on the Wheel tab. [onResult] says whether the phone actually sent it. */
    fun sendTest(context: Context, onResult: (Boolean) -> Unit): Boolean {
        init(context)
        val number = SosText.cleanNumber(SettingsStore.sosNumber())
        if (!SosText.looksLikeNumber(number)) return false
        return sendText(number, SosText.test(SettingsStore.sosName()), onResult)
    }

    @SuppressLint("MissingPermission")
    private fun call(number: String): Boolean {
        if (!granted(appContext, Manifest.permission.CALL_PHONE)) return false
        return try {
            val telecom = appContext.getSystemService(TelecomManager::class.java) ?: return false
            telecom.placeCall(Uri.fromParts("tel", number, null), Bundle())
            // Try the loudspeaker (earbuds, if connected, stay in use). Best effort.
            handler.postDelayed({ speakerOn() }, 4_000)
            true
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun speakerOn() {
        try {
            val audio = appContext.getSystemService(AudioManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val headset = audio.availableCommunicationDevices.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                }
                if (headset) return
                audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { audio.setCommunicationDevice(it) }
            } else {
                if (!audio.isBluetoothScoOn && !audio.isWiredHeadsetOn) audio.isSpeakerphoneOn = true
            }
        } catch (_: Exception) {
        }
    }

    // ================= Location =================

    /** During the countdown, ask for a fresh GPS fix (Android 11+) in case no trip is recording. */
    @SuppressLint("MissingPermission")
    private fun requestFreshFix() {
        freshFix = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (!granted(appContext, Manifest.permission.ACCESS_FINE_LOCATION)) return
        try {
            val lm = appContext.getSystemService(LocationManager::class.java) ?: return
            val signal = CancellationSignal()
            fixSignal = signal
            lm.getCurrentLocation(LocationManager.GPS_PROVIDER, signal, appContext.mainExecutor) { loc ->
                if (loc != null) freshFix = loc
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun bestLocation(): SosText.Where? {
        val now = System.currentTimeMillis()
        val candidates = mutableListOf<Location>()
        LocationTracker.location.value?.let { candidates.add(it) }
        freshFix?.let { candidates.add(it) }
        if (granted(appContext, Manifest.permission.ACCESS_FINE_LOCATION)) {
            try {
                val lm = appContext.getSystemService(LocationManager::class.java)
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { p ->
                    lm?.getLastKnownLocation(p)?.let { candidates.add(it) }
                }
            } catch (_: Exception) {
            }
        }
        val best = candidates.maxByOrNull { it.time } ?: return null
        return SosText.Where(
            lat = best.latitude,
            lon = best.longitude,
            accuracyM = if (best.hasAccuracy()) best.accuracy.toDouble() else null,
            ageSec = ((now - best.time) / 1000).coerceAtLeast(0),
        )
    }
}
