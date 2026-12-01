package org.noobie.app

import android.Manifest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import org.noobie.app.alerts.RideAlerts
import org.noobie.app.alerts.RideState
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.alerts.Voice
import org.noobie.app.ble.WheelLink
import org.noobie.app.ble.WheelLink.LinkState
import org.noobie.app.service.RideService
import org.noobie.app.trips.LocationTracker
import org.noobie.app.trips.TripRecorder
import org.noobie.app.ui.BottomBar
import org.noobie.app.ui.ConnectScreen
import org.noobie.app.ui.LiveDataScreen
import org.noobie.app.ui.MapScreen
import org.noobie.app.ui.RideScreen
import org.noobie.app.ui.Tab
import org.noobie.app.ui.TripsScreen
import org.noobie.app.ui.duration
import org.noobie.app.ui.theme.NoobieTheme
import org.noobie.app.wheel.FakeWheel
import org.noobie.app.wheel.WheelData

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Light status-bar icons on our dark background, even if the phone is in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        // Keep the screen on while the app is open (needed while riding).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WheelLink.init(this)
        SettingsStore.init(this)
        Voice.init(this)

        setContent {
            NoobieTheme {
                var tabName by rememberSaveable { mutableStateOf(Tab.RIDE.name) }
                val tab = Tab.valueOf(tabName)

                val pretend = remember { FakeWheel().readings() }
                val pretendData by pretend.collectAsState(initial = WheelData())
                val realData by WheelLink.wheelData.collectAsState()
                val link by WheelLink.status.collectAsState()
                val settings by SettingsStore.settings.collectAsState()
                val trip by TripRecorder.state.collectAsState()
                val tripLimit by RideState.tripLimitMph.collectAsState()

                // Location permission is asked the first time you start a trip with GPS route on.
                // Whatever the answer, the trip starts (without a route if location is refused).
                val locationLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { _ -> RideService.startTrip(this@MainActivity) }

                fun onTripClick() {
                    when {
                        trip.recording -> RideService.stopTrip(this@MainActivity)
                        settings.gpsRoute && !LocationTracker.hasPermission(this@MainActivity) ->
                            locationLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            )
                        else -> RideService.startTrip(this@MainActivity)
                    }
                }

                // Clock that ticks twice a second, used to spot stale wheel data.
                val now by produceState(System.currentTimeMillis()) {
                    while (true) {
                        delay(500)
                        value = System.currentTimeMillis()
                    }
                }

                // SAFETY: once you've chosen a real wheel, never fall back to pretend numbers.
                // If the link drops, keep the last real numbers and mark them stale.
                val usingRealWheel = link.state != LinkState.DISCONNECTED
                val real = realData
                val alarmKmh = settings.speedAlertMph / RideAlerts.MILES_PER_KM
                val shown: WheelData = (if (usingRealWheel && real != null) real else pretendData)
                    .copy(alarmSpeedKmh = alarmKmh)
                // Safe speed (real wheel only): where load would reach your power alarm under a firm push.
                val safeMph: Double? = if (usingRealWheel && real != null) {
                    real.safeSpeedKmh(if (settings.powerAlarmPercent > 0) settings.powerAlarmPercent else 80)
                        ?.let { it * RideAlerts.MILES_PER_KM }
                } else {
                    null
                }
                val stale = usingRealWheel &&
                    (real == null || now - real.updatedAtMs > 2_000 || link.state != LinkState.CONNECTED)

                val linkText = when (link.state) {
                    LinkState.CONNECTED -> if (stale) "${link.deviceName} · No data" else link.deviceName
                    LinkState.CONNECTING -> "Connecting…"
                    LinkState.RECONNECTING -> "Reconnecting…"
                    LinkState.DISCONNECTED -> "Pretend wheel · Connect"
                }

                // Back button on any other tab returns to Ride.
                BackHandler(enabled = tab != Tab.RIDE) { tabName = Tab.RIDE.name }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (tab) {
                                Tab.RIDE -> RideScreen(
                                    data = shown,
                                    linkText = linkText,
                                    linkOn = link.state == LinkState.CONNECTED && !stale,
                                    stale = stale,
                                    onLinkClick = { tabName = Tab.WHEEL.name },
                                    tripRecording = trip.recording,
                                    tripStatus = duration(trip.summary.durationSec) + " · " +
                                        String.format(java.util.Locale.US, "%.2f mi", trip.summary.distanceKm * RideAlerts.MILES_PER_KM),
                                    tripMiles = if (trip.recording) trip.summary.distanceKm * RideAlerts.MILES_PER_KM else null,
                                    onTripClick = { onTripClick() },
                                    safeMph = safeMph,
                                    limitMph = if (usingRealWheel) tripLimit else null,
                                )
                                Tab.LIVE -> LiveDataScreen(
                                    data = shown,
                                    stale = stale,
                                    safeMph = safeMph,
                                    limitMph = if (usingRealWheel) tripLimit else null,
                                )
                                Tab.TRIPS -> TripsScreen()
                                Tab.MAP -> MapScreen()
                                Tab.WHEEL -> ConnectScreen()
                            }
                        }
                        BottomBar(selected = tab, onSelect = { tabName = it.name })
                    }
                }
            }
        }
    }
}
