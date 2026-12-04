package org.noobie.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.alerts.Sos
import org.noobie.app.alerts.Guard
import org.noobie.app.alerts.Voice
import org.noobie.app.trips.HazardStore
import org.noobie.app.trips.LocationTracker
import org.noobie.app.trips.TripRecorder
import org.noobie.app.wheel.Units
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Talks to the Noobie Stick (an M5Stack StickS3 on your wrist or glove).
 * Noobie stays the only thing connected to the wheel and passes speed, battery and load on to
 * the stick 4 times a second. The stick sends back button presses.
 *
 * Runs inside the ride service: [start] when the service starts, [stop] when it ends.
 */
@SuppressLint("MissingPermission") // Bluetooth permission is checked before the service starts.
object StickLink {

    enum class State { NONE, SEARCHING, CONNECTING, CONNECTED, NOT_FOUND }

    private val _state = MutableStateFlow(State.NONE)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _stickName = MutableStateFlow("")
    val stickName: StateFlow<String> = _stickName.asStateFlow()

    private lateinit var appContext: Context
    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var dataChar: BluetoothGattCharacteristic? = null
    private var running = false
    private var lastConnectTryMs = 0L

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    private fun adapter(): BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    // ================= Life cycle (ride service) =================

    fun start(context: Context) {
        init(context)
        if (running) return
        running = true
        handler.post(sendLoop)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(sendLoop)
        stopSearch()
        closeGatt()
        _state.value = State.NONE
    }

    /** Every 250 ms: keep the link up (retry every 10 s) and send the latest numbers. */
    private val sendLoop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            val address = SettingsStore.stickAddress()
            if (address.isNotEmpty() && gatt == null && _state.value != State.SEARCHING &&
                now - lastConnectTryMs > RETRY_MS
            ) {
                lastConnectTryMs = now
                connect(address)
            }
            send(now)
            handler.postDelayed(this, SEND_EVERY_MS)
        }
    }

    // ================= Finding the stick (Wheel tab button) =================

    /** Looks for a stick for 15 s; the first one found is remembered and connected. */
    fun search(context: Context) {
        init(context)
        val scanner = adapter()?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: run {
            _state.value = State.NOT_FOUND
            return
        }
        stopSearch()
        closeGatt()
        _state.value = State.SEARCHING
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(StickPacket.SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, scanCallback)
        handler.postDelayed(searchTimeout, SEARCH_MS)
    }

    /** Forget the stick: Noobie stops connecting to it. */
    fun forget() {
        stopSearch()
        closeGatt()
        SettingsStore.setStickAddress("")
        _stickName.value = ""
        _state.value = State.NONE
    }

    private val searchTimeout = Runnable {
        stopSearch()
        if (_state.value == State.SEARCHING) _state.value = State.NOT_FOUND
    }

    private fun stopSearch() {
        handler.removeCallbacks(searchTimeout)
        try {
            adapter()?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (_state.value != State.SEARCHING) return
            stopSearch()
            SettingsStore.setStickAddress(result.device.address)
            _stickName.value = result.scanRecord?.deviceName ?: "Noobie Stick"
            lastConnectTryMs = System.currentTimeMillis()
            connect(result.device.address)
        }

        override fun onScanFailed(errorCode: Int) {
            _state.value = State.NOT_FOUND
        }
    }

    // ================= Connection =================

    private fun connect(address: String) {
        val device: BluetoothDevice = try {
            adapter()?.getRemoteDevice(address) ?: return
        } catch (_: IllegalArgumentException) {
            return
        }
        _state.value = State.CONNECTING
        gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt() {
        dataChar = null
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (g == gatt) {
                        closeGatt()
                        // The send loop tries again in 10 s.
                        if (SettingsStore.stickAddress().isNotEmpty()) _state.value = State.CONNECTING
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                val service = g.getService(StickPacket.SERVICE)
                val data = service?.getCharacteristic(StickPacket.DATA)
                val button = service?.getCharacteristic(StickPacket.BUTTON)
                if (data == null || button == null) {
                    closeGatt()
                    return@post
                }
                dataChar = data
                if (_stickName.value.isEmpty()) _stickName.value = g.device.name ?: "Noobie Stick"
                g.setCharacteristicNotification(button, true)
                button.getDescriptor(CCCD)?.let { enableNotify(g, it) }
                _state.value = State.CONNECTED
            }
        }

        @Deprecated("Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            onButton(c.uuid, c.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onButton(c.uuid, value)
        }
    }

    // ================= Sending =================

    private fun send(now: Long) {
        val g = gatt ?: return
        val c = dataChar ?: return
        if (_state.value != State.CONNECTED) return
        writeNoResponse(g, c, StickPacket.encode(currentInfo(now)))
    }

    /** What the stick should show right now, in the rider's units. */
    private fun currentInfo(now: Long): StickPacket.Info {
        val s = SettingsStore.settings.value
        val m = s.metric
        val d = WheelLink.wheelData.value
        val live = d != null && WheelLink.status.value.state == WheelLink.LinkState.CONNECTED &&
            now - d.updatedAtMs < 2_000
        val recording = TripRecorder.state.value.recording
        return StickPacket.Info(
            metric = m,
            wheelLive = live,
            recording = recording,
            gpsLost = recording && LocationTracker.running && LocationTracker.fixAgeMs(now) > 30_000,
            speed = if (live) Units.speed(d!!.speedKmh, m) else 0.0,
            batteryPercent = if (live && d!!.voltageKnown) d.batteryPercent else null,
            loadPercent = if (live) d!!.loadPercent.takeIf { it >= 0 } else null,
            alarmPercent = s.powerAlarmPercent,
            safeSpeed = if (live) d!!.safeSpeedKmh(s.powerAlarmPercent)?.let { Units.speed(it, m) } else null,
            temperature = if (live) Units.temp(d!!.temperatureC, m) else null,
            tripDistance = Units.distance(TripRecorder.state.value.summary.distanceKm, m),
            speedAlert = Units.speed(s.speedAlertKmh, m),
            sos = Sos.stickCode(),
            guard = Guard.stickCode(),
        )
    }

    // ================= Buttons =================

    private fun onButton(uuid: UUID, value: ByteArray) {
        if (uuid != StickPacket.BUTTON || value.isEmpty()) return
        val button = StickPacket.Button.of(value[0].toInt() and 0xFF) ?: return
        handler.post {
            // Guard alarm going off: any button on the stick stops it.
            if (Guard.state.value.phase == Guard.Phase.ALARM && button != StickPacket.Button.SOS) {
                Guard.disarm()
                return@post
            }
            // During the emergency countdown, any button cancels it.
            if (Sos.state.value.phase == Sos.Phase.COUNTDOWN && button != StickPacket.Button.SOS) {
                Sos.cancel()
                return@post
            }
            when (button) {
                StickPacket.Button.SOS -> Sos.start(appContext)
                StickPacket.Button.SOS_CANCEL -> Sos.cancel()
                // Big front button: say how things are.
                StickPacket.Button.A_SHORT -> Voice.speak(statusText(System.currentTimeMillis()))
                // Hold the front button: mark a hazard (pothole, glass...) where you are.
                StickPacket.Button.A_LONG -> {
                    val h = HazardStore.markHere(appContext)
                    Voice.speak(if (h != null) "Hazard marked." else "No GPS position. Hazard not marked.")
                }
                // Side button presses only change the stick's own screen.
                StickPacket.Button.B_SHORT, StickPacket.Button.B_LONG -> Unit
            }
        }
    }

    /** "21 miles per hour. Battery 64 percent. Load 48 percent. Safe speed 25." */
    fun statusText(now: Long): String {
        val i = currentInfo(now)
        if (!i.wheelLive) return "No wheel data."
        val unit = Units.speedWords(i.metric)
        val parts = mutableListOf("${i.speed.roundToInt()} $unit.")
        i.batteryPercent?.let { parts.add("Battery $it percent.") }
        i.loadPercent?.let { parts.add("Load $it percent.") }
        i.safeSpeed?.let { parts.add("Safe speed ${it.roundToInt()}.") }
        return parts.joinToString(" ")
    }

    // ================= Bluetooth helpers =================

    @Suppress("DEPRECATION")
    private fun writeNoResponse(g: BluetoothGatt, c: BluetoothGattCharacteristic, bytes: ByteArray): Boolean =
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                c.value = bytes
                g.writeCharacteristic(c)
            }
        } catch (_: Exception) {
            false
        }

    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, cccd: BluetoothGattDescriptor): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }

    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private const val SEND_EVERY_MS = 250L
    private const val RETRY_MS = 10_000L
    private const val SEARCH_MS = 15_000L
}
