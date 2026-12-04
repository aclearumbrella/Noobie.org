package org.noobie.app.alerts

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.wheel.LoadModel
import org.noobie.app.wheel.Units

/** Saves the rider's voice and alert settings on the phone (survives app restarts). */
object SettingsStore {

    private lateinit var prefs: SharedPreferences

    private val _settings = MutableStateFlow(AlertSettings())
    val settings: StateFlow<AlertSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("noobie_settings", Context.MODE_PRIVATE)
        // Older versions saved the speed alert in whole mph and the temperature alarm in whole °F.
        // Read the new km/h and °C values; if they're missing, convert the old ones once.
        val speedKmh = if (prefs.contains(KEY_SPEED_KMH)) {
            prefs.getFloat(KEY_SPEED_KMH, 0f).toDouble()
        } else {
            prefs.getInt(KEY_SPEED_OLD_MPH, 15) / Units.MILES_PER_KM
        }
        val tempC = if (prefs.contains(KEY_TEMP_C)) {
            prefs.getFloat(KEY_TEMP_C, 60f).toDouble()
        } else {
            val f = prefs.getInt(KEY_TEMP_OLD_F, 140)
            if (f == 0) 0.0 else Units.fToCelsius(f.toDouble())
        }
        _settings.value = AlertSettings(
            voiceOn = prefs.getBoolean(KEY_VOICE, true),
            metric = prefs.getBoolean(KEY_METRIC, false),
            speedAlertKmh = speedKmh,
            reportEveryDistance = prefs.getFloat(KEY_REPORT, 1f).toDouble(),
            reportEverySec = prefs.getInt(KEY_REPORT_SEC, 60),
            powerAlarmPercent = DEFAULT_POWER_ALARM, // per wheel: see useWheel()
            tempAlarmC = tempC,
            gpsRoute = prefs.getBoolean(KEY_GPS, true),
            autoStartTrip = prefs.getBoolean(KEY_AUTO_TRIP, false),
            safeSpeedVoice = prefs.getBoolean(KEY_SAFE_VOICE, true),
            streetMap = prefs.getBoolean(KEY_STREET_MAP, true),
            preflightLimit = prefs.getBoolean(KEY_PREFLIGHT, true),
            onlyWhenMoving = prefs.getBoolean(KEY_ONLY_MOVING, true),
            showOnLockScreen = prefs.getBoolean(KEY_LOCK_SCREEN, false),
        )
    }

    /**
     * A wheel connected: load its own power alarm and speed correction.
     * A wheel seen for the first time gets the default power alarm (80 %) and no correction yet.
     */
    fun useWheel(wheelName: String) {
        val s = _settings.value
        if (wheelName.isEmpty() || !::prefs.isInitialized) return
        // Remember every wheel we've met, so older trips can be assigned to it.
        prefs.edit().putBoolean(wheelKey(wheelName, "seen"), true).apply()
        _settings.value = s.copy(
            wheelName = wheelName,
            powerAlarmPercent = prefs.getInt(wheelKey(wheelName, "power"), DEFAULT_POWER_ALARM),
            speedCorrection = prefs.getBoolean(wheelKey(wheelName, "speedCorrection"), true),
            speedFactor = prefs.getFloat(wheelKey(wheelName, "speedFactor"), 1f).toDouble(),
            speedFactorSeconds = prefs.getInt(wheelKey(wheelName, "speedFactorSec"), 0),
        )
    }

    /**
     * After a ride: blend a new GPS measurement of this wheel's speed error into what was known.
     * [measured] = real speed ÷ wheel speed; [seconds] = how many good GPS seconds it came from.
     */
    fun addSpeedCalibration(wheelName: String, measured: Double, seconds: Int) {
        if (!::prefs.isInitialized || wheelName.isEmpty() || seconds <= 0) return
        if (measured !in 0.7..1.3) return // not believable: ignore
        val oldF = prefs.getFloat(wheelKey(wheelName, "speedFactor"), 1f).toDouble()
        val oldN = prefs.getInt(wheelKey(wheelName, "speedFactorSec"), 0)
        // Weighted average, capped so newer rides (new tyre, pressure) still count.
        val keepN = minOf(oldN, MAX_CALIBRATION_WEIGHT)
        val newF = (oldF * keepN + measured * seconds) / (keepN + seconds)
        val newN = minOf(keepN + seconds, MAX_CALIBRATION_WEIGHT * 2)
        prefs.edit()
            .putFloat(wheelKey(wheelName, "speedFactor"), newF.toFloat())
            .putInt(wheelKey(wheelName, "speedFactorSec"), newN)
            .apply()
        val s = _settings.value
        if (s.wheelName == wheelName) _settings.value = s.copy(speedFactor = newF, speedFactorSeconds = newN)
    }

    fun update(newSettings: AlertSettings) {
        _settings.value = newSettings
        if (::prefs.isInitialized && newSettings.wheelName.isNotEmpty()) {
            prefs.edit()
                .putInt(wheelKey(newSettings.wheelName, "power"), newSettings.powerAlarmPercent)
                .putBoolean(wheelKey(newSettings.wheelName, "speedCorrection"), newSettings.speedCorrection)
                .apply()
        }
        if (::prefs.isInitialized) {
            prefs.edit()
                .putBoolean(KEY_VOICE, newSettings.voiceOn)
                .putBoolean(KEY_METRIC, newSettings.metric)
                .putFloat(KEY_SPEED_KMH, newSettings.speedAlertKmh.toFloat())
                .putFloat(KEY_REPORT, newSettings.reportEveryDistance.toFloat())
                .putInt(KEY_REPORT_SEC, newSettings.reportEverySec)
                .putFloat(KEY_TEMP_C, newSettings.tempAlarmC.toFloat())
                .putBoolean(KEY_GPS, newSettings.gpsRoute)
                .putBoolean(KEY_AUTO_TRIP, newSettings.autoStartTrip)
                .putBoolean(KEY_SAFE_VOICE, newSettings.safeSpeedVoice)
                .putBoolean(KEY_STREET_MAP, newSettings.streetMap)
                .putBoolean(KEY_PREFLIGHT, newSettings.preflightLimit)
                .putBoolean(KEY_ONLY_MOVING, newSettings.onlyWhenMoving)
                .putBoolean(KEY_LOCK_SCREEN, newSettings.showOnLockScreen)
                .apply()
        }
    }

    /** Every wheel this phone has connected to (newest connection's name included). */
    fun knownWheels(): List<String> {
        val names = sortedSetOf<String>()
        if (::prefs.isInitialized) {
            prefs.all.keys.forEach { k ->
                if (k.startsWith("wheel|")) k.split("|").getOrNull(1)?.takeIf { it.isNotEmpty() }?.let(names::add)
            }
        }
        _settings.value.wheelName.takeIf { it.isNotEmpty() }?.let(names::add)
        return names.toList()
    }

    /** The wheel the rider said an older trip (recorded before wheel names were saved) was ridden on. */
    fun tripWheel(tripFileName: String): String =
        if (::prefs.isInitialized) prefs.getString(tripKey(tripFileName), "") ?: "" else ""

    fun setTripWheel(tripFileName: String, wheelName: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(tripKey(tripFileName), wheelName).apply()
    }

    fun forgetTrip(tripFileName: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().remove(tripKey(tripFileName)).apply()
    }

    /** The Noobie Stick (wrist display) this phone connects to; empty = none. */
    fun stickAddress(): String =
        if (::prefs.isInitialized) prefs.getString(STICK_KEY, "") ?: "" else ""

    fun setStickAddress(address: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(STICK_KEY, address).apply()
    }

    private const val STICK_KEY = "stick|address"

    /** Emergency contact for the SOS button (name can be empty). */
    fun sosName(): String = if (::prefs.isInitialized) prefs.getString(SOS_NAME, "") ?: "" else ""
    fun sosNumber(): String = if (::prefs.isInitialized) prefs.getString(SOS_NUMBER, "") ?: "" else ""

    fun setSos(name: String, number: String) {
        if (!::prefs.isInitialized) return
        prefs.edit().putString(SOS_NAME, name.trim()).putString(SOS_NUMBER, number.trim()).apply()
    }

    private const val SOS_NAME = "sos|name"
    private const val SOS_NUMBER = "sos|number"

    private fun tripKey(tripFileName: String) = "trip|$tripFileName|wheel"

    private fun wheelKey(wheelName: String, what: String) = "wheel|$wheelName|$what"
    private const val DEFAULT_POWER_ALARM = 80
    /** Seconds of GPS a speed correction can weigh before newer rides take over. */
    private const val MAX_CALIBRATION_WEIGHT = 3600

    private const val KEY_VOICE = "voice_on"
    private const val KEY_METRIC = "metric_units"
    private const val KEY_SPEED_OLD_MPH = "speed_alert_mph" // read once to convert, then unused
    private const val KEY_SPEED_KMH = "speed_alert_kmh"
    /** Same key as before: it now means miles OR km, whichever units are chosen. */
    private const val KEY_REPORT = "report_every_miles"
    private const val KEY_REPORT_SEC = "report_every_sec"
    private const val KEY_TEMP_OLD_F = "temp_alarm_f" // read once to convert, then unused
    private const val KEY_TEMP_C = "temp_alarm_c"
    private const val KEY_GPS = "gps_route"
    private const val KEY_AUTO_TRIP = "auto_start_trip"
    private const val KEY_SAFE_VOICE = "safe_speed_voice"
    private const val KEY_STREET_MAP = "street_map"
    private const val KEY_PREFLIGHT = "preflight_limit"
    private const val KEY_ONLY_MOVING = "only_when_moving"
    private const val KEY_LOCK_SCREEN = "show_on_lock_screen"

    // ---------- Safe speed model, saved per wheel ----------

    private fun modelKey(wheelName: String, part: String) = "model|$wheelName|$part"

    /** The model learned on earlier rides with this wheel, or null if none yet. */
    fun loadModel(wheelName: String): LoadModel? {
        if (!::prefs.isInitialized) return null
        val k = prefs.getFloat(modelKey(wheelName, "k"), 0f).toDouble()
        if (k <= 0) return null
        return LoadModel(
            k = k,
            r = prefs.getFloat(modelKey(wheelName, "r"), 0f).toDouble(),
            sag = prefs.getFloat(modelKey(wheelName, "sag"), LoadModel.DEFAULT_SAG.toFloat()).toDouble(),
            samples = prefs.getInt(modelKey(wheelName, "n"), 0),
        )
    }

    fun saveModel(wheelName: String, model: LoadModel) {
        if (!::prefs.isInitialized || !model.ready) return
        prefs.edit()
            .putFloat(modelKey(wheelName, "k"), model.k.toFloat())
            .putFloat(modelKey(wheelName, "r"), model.r.toFloat())
            .putFloat(modelKey(wheelName, "sag"), model.sag.toFloat())
            .putInt(modelKey(wheelName, "n"), model.samples)
            .apply()
    }

    /** Forget what was learned for a wheel (Safe speed starts over). */
    fun forgetModel(wheelName: String) {
        if (!::prefs.isInitialized) return
        prefs.edit()
            .remove(modelKey(wheelName, "k")).remove(modelKey(wheelName, "r"))
            .remove(modelKey(wheelName, "sag")).remove(modelKey(wheelName, "n"))
            .apply()
    }
}
