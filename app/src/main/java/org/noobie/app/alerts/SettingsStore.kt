package org.noobie.app.alerts

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
            powerAlarmPercent = prefs.getInt(KEY_POWER, 80),
            tempAlarmF = prefs.getInt(KEY_TEMP, 140),
        )
    }

    fun update(newSettings: AlertSettings) {
        _settings.value = newSettings
        if (::prefs.isInitialized) {
            prefs.edit()
                .putBoolean(KEY_VOICE, newSettings.voiceOn)
                .putInt(KEY_SPEED, newSettings.speedAlertMph)
                .putFloat(KEY_REPORT, newSettings.reportEveryMiles.toFloat())
                .putInt(KEY_POWER, newSettings.powerAlarmPercent)
                .putInt(KEY_TEMP, newSettings.tempAlarmF)
                .apply()
        }
    }

    private const val KEY_VOICE = "voice_on"
    private const val KEY_SPEED = "speed_alert_mph"
    private const val KEY_REPORT = "report_every_miles"
    private const val KEY_POWER = "power_alarm_percent"
    private const val KEY_TEMP = "temp_alarm_f"
}
