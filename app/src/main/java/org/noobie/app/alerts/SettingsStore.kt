package org.noobie.app.alerts

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.wheel.LoadModel

/** Saves the rider's voice and alert settings on the phone (survives app restarts). */
object SettingsStore {

    private lateinit var prefs: SharedPreferences

    private val _settings = MutableStateFlow(AlertSettings())
    val settings: StateFlow<AlertSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("noobie_settings", Context.MODE_PRIVATE)
        _settings.value = AlertSettings(
            voiceOn = prefs.getBoolean(KEY_VOICE, true),
            speedAlertMph = prefs.getInt(KEY_SPEED, 15),
            reportEveryMiles = prefs.getFloat(KEY_REPORT, 1f).toDouble(),
            reportEverySec = prefs.getInt(KEY_REPORT_SEC, 60),
            powerAlarmPercent = prefs.getInt(KEY_POWER, 80),
            tempAlarmF = prefs.getInt(KEY_TEMP, 140),
            gpsRoute = prefs.getBoolean(KEY_GPS, true),
            autoStartTrip = prefs.getBoolean(KEY_AUTO_TRIP, false),
            safeSpeedVoice = prefs.getBoolean(KEY_SAFE_VOICE, true),
            streetMap = prefs.getBoolean(KEY_STREET_MAP, true),
            preflightLimit = prefs.getBoolean(KEY_PREFLIGHT, true),
        )
    }

    fun update(newSettings: AlertSettings) {
        _settings.value = newSettings
        if (::prefs.isInitialized) {
            prefs.edit()
                .putBoolean(KEY_VOICE, newSettings.voiceOn)
                .putInt(KEY_SPEED, newSettings.speedAlertMph)
                .putFloat(KEY_REPORT, newSettings.reportEveryMiles.toFloat())
                .putInt(KEY_REPORT_SEC, newSettings.reportEverySec)
                .putInt(KEY_POWER, newSettings.powerAlarmPercent)
                .putInt(KEY_TEMP, newSettings.tempAlarmF)
                .putBoolean(KEY_GPS, newSettings.gpsRoute)
                .putBoolean(KEY_AUTO_TRIP, newSettings.autoStartTrip)
                .putBoolean(KEY_SAFE_VOICE, newSettings.safeSpeedVoice)
                .putBoolean(KEY_STREET_MAP, newSettings.streetMap)
                .putBoolean(KEY_PREFLIGHT, newSettings.preflightLimit)
                .apply()
        }
    }

    private const val KEY_VOICE = "voice_on"
    private const val KEY_SPEED = "speed_alert_mph"
    private const val KEY_REPORT = "report_every_miles"
    private const val KEY_REPORT_SEC = "report_every_sec"
    private const val KEY_POWER = "power_alarm_percent"
    private const val KEY_TEMP = "temp_alarm_f"
    private const val KEY_GPS = "gps_route"
    private const val KEY_AUTO_TRIP = "auto_start_trip"
    private const val KEY_SAFE_VOICE = "safe_speed_voice"
    private const val KEY_STREET_MAP = "street_map"
    private const val KEY_PREFLIGHT = "preflight_limit"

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
