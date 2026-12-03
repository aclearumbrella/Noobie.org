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
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.noobie.app.alerts.SettingsStore
import org.noobie.app.wheel.Decoders
import org.noobie.app.wheel.LoadModel
import org.noobie.app.wheel.WheelData
import org.noobie.app.wheel.WheelDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Bluetooth link to a real wheel.
 *
 * SAFETY RULE: Noobie never changes a wheel setting.
 * It writes only two things:
 *  1. the phone-side "notify me" switch (CCCD) on the wheel's data channel, and
 *  2. allow-listed information requests (see ReadOnlyRequests), sent through
 *     sendInfoRequest(), which blocks anything not on the list.
 *
 * Brands: the decoder is picked from the data channel and the wheel's name (see Decoders):
 * KingSong, Begode/Gotway, Veteran/Leaperkim, Inmotion V9/V11–V14.
 */
@SuppressLint("MissingPermission") // permissions are checked before scan/connect (see BlePermissions)
object WheelLink {

    enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

    data class LinkStatus(
        val state: LinkState = LinkState.DISCONNECTED,
        val deviceName: String = "",
        val detail: String = "",
        /** false = connected, but Noobie can't read this wheel's data yet (only KingSong so far). */
        val supported: Boolean = true,
    )

    data class FoundDevice(
        val name: String,
        val address: String,
        val rssi: Int,
        val likelyWheel: Boolean,
    )

    // ---- Known wheel data channels (service UUID to the characteristic that sends data) ----
    private fun uuid16(short: String): UUID = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")

    private val CCCD: UUID = uuid16("2902") // standard "notify me" switch
    private val KNOWN_DATA_CHANNELS = listOf(
        // KingSong (also Begode/Gotway, Veteran)
        uuid16("ffe0") to uuid16("ffe1"),
        // Inmotion V9/V11/V12/V13 and newer (Nordic UART style)
        UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e") to
            UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
        // Older Inmotion (V5/V8)
        uuid16("ffe0") to uuid16("ffe4"),
    )
    private val WHEEL_NAME_HINTS = listOf(
        "KS", "KINGSONG", "INMOTION", "V5", "V8", "V9", "V10", "V11", "V12", "V13", "V14",
        "GOTWAY", "BEGODE", "EXTREMEBULL", "VETERAN", "LEAPERKIM", "LK", "SHERMAN", "PATTON", "LYNX",
        "ORYX", "ABRAMS", "NOSFET", "ROCKW",
    )

    private const val SCAN_MILLIS = 15_000L
    private const val RECONNECT_MILLIS = 3_000L
    private const val MAX_LOG_LINES = 300
    private const val POLL_MILLIS = 100L
    private val NORDIC_UART_WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")

    // ---- State the screens watch ----
    private val _devices = MutableStateFlow<List<FoundDevice>>(emptyList())
    val devices: StateFlow<List<FoundDevice>> = _devices.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _status = MutableStateFlow(LinkStatus())
    val status: StateFlow<LinkStatus> = _status.asStateFlow()

    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _packetCount = MutableStateFlow(0L)
    val packetCount: StateFlow<Long> = _packetCount.asStateFlow()

    /** Decoded numbers from the real wheel; null until the first packet is understood. */
    private val _wheelData = MutableStateFlow<WheelData?>(null)
    val wheelData: StateFlow<WheelData?> = _wheelData.asStateFlow()
    private var decoder: WheelDecoder? = null

    // ---- Internals ----
    private lateinit var appContext: Context
    private val handler = Handler(Looper.getMainLooper())
    private val logLines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private var gatt: BluetoothGatt? = null
    private var targetAddress: String = ""
    private var targetName: String = ""
    private var userWantsConnection = false

    // Per-connection flags (reset in openGatt)
    private var discoveryStarted = false
    private var subscribed = false
    private var nameRetryUsed = false
    private var dataChannel: BluetoothGattCharacteristic? = null
    /** Where questions are written: the data channel itself (KingSong) or a separate one (Inmotion). */
    private var writeChannel: BluetoothGattCharacteristic? = null
    private var sentCount = 0

    /** Wheels that only send data when asked (Inmotion): ask about 10 times a second if the decoder wants. */
    private val pollRunnable = object : Runnable {
        override fun run() {
            val g = gatt ?: return
            decoder?.nextRequest(System.currentTimeMillis())?.let { sendInfoRequest(g, it, "data request") }
            handler.postDelayed(this, POLL_MILLIS)
        }
    }

    /** If no data arrives 3 s after subscribing, ask for the name once more. */
    private val noDataCheck = Runnable {
        val g = gatt
        if (g != null && _packetCount.value == 0L && !nameRetryUsed) {
            nameRetryUsed = true
            addLog("No data yet. Asking once more.")
            requestName(g)
        }
    }

    fun init(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
    }

    fun setMessage(text: String) {
        _message.value = text
    }

    private fun adapter(): BluetoothAdapter? =
        appContext.getSystemService(BluetoothManager::class.java)?.adapter

    // ================= Scanning =================

    fun startScan() {
        val adapter = adapter()
        if (adapter == null) {
            setMessage("This phone has no Bluetooth.")
            return
        }
        if (!adapter.isEnabled) {
            setMessage("Bluetooth is off. Turn it on, then scan again.")
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            setMessage("Bluetooth scanner not ready. Try again in a moment.")
            return
        }
        stopScan()
        _devices.value = emptyList()
        setMessage("Scanning for 15 seconds. Turn the wheel on and keep it close.")
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        _scanning.value = true
        handler.postDelayed(stopScanRunnable, SCAN_MILLIS)
    }

    fun stopScan() {
        handler.removeCallbacks(stopScanRunnable)
        if (_scanning.value) {
            adapter()?.bluetoothLeScanner?.stopScan(scanCallback)
            _scanning.value = false
            if (_devices.value.isEmpty()) setMessage("No devices found. Is the wheel on?")
            else setMessage("")
        }
    }

    private val stopScanRunnable = Runnable { stopScan() }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name ?: return
            if (name.isBlank()) return
            val upper = name.uppercase(Locale.US)
            val found = FoundDevice(
                name = name,
                address = result.device.address,
                rssi = result.rssi,
                likelyWheel = WHEEL_NAME_HINTS.any { upper.startsWith(it) || upper.contains(it) },
            )
            val others = _devices.value.filterNot { it.address == found.address }
            _devices.value = (others + found)
                .sortedWith(compareByDescending<FoundDevice> { it.likelyWheel }.thenByDescending { it.rssi })
        }

        override fun onScanFailed(errorCode: Int) {
            _scanning.value = false
            setMessage("Scan failed (code $errorCode). Turn Bluetooth off and on, then try again.")
        }
    }

    // ================= Connecting =================

    fun connect(device: FoundDevice) {
        stopScan()
        disconnectQuietly()
        clearLog()
        targetAddress = device.address
        targetName = device.name
        // This wheel's own power alarm and speed correction.
        SettingsStore.useWheel(device.name)
        userWantsConnection = true
        _wheelData.value = null
        decoder = null // picked once the wheel's data channel is found (see subscribe)
        addLog("Connecting to ${device.name} (${device.address})")
        openGatt(reconnecting = false)
    }

    fun disconnect() {
        userWantsConnection = false
        disconnectQuietly()
        _status.value = LinkStatus(LinkState.DISCONNECTED)
        addLog("Disconnected by you")
    }

    private fun disconnectQuietly() {
        handler.removeCallbacks(reconnectRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(noDataCheck)
        gatt?.let {
            it.disconnect()
            it.close()
        }
        gatt = null
    }

    private val reconnectRunnable = Runnable {
        if (userWantsConnection) openGatt(reconnecting = true)
    }

    private fun openGatt(reconnecting: Boolean) {
        val device: BluetoothDevice = adapter()?.getRemoteDevice(targetAddress) ?: return
        discoveryStarted = false
        subscribed = false
        nameRetryUsed = false
        dataChannel = null
        writeChannel = null
        sentCount = 0
        handler.removeCallbacks(noDataCheck)
        handler.removeCallbacks(pollRunnable)
        _status.value = LinkStatus(
            state = if (reconnecting) LinkState.RECONNECTING else LinkState.CONNECTING,
            deviceName = targetName,
            detail = if (reconnecting) "Trying again…" else "Connecting…",
        )
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Some phones report "connected" twice; act on the first one only.
                    if (discoveryStarted) return
                    discoveryStarted = true
                    addLog("Connected (status $status). Looking for the data channel…")
                    handler.post { g.discoverServices() }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    handler.removeCallbacks(noDataCheck)
                    handler.removeCallbacks(pollRunnable)
                    g.close()
                    if (gatt === g) gatt = null
                    if (userWantsConnection) {
                        addLog("Connection lost (status $status). Retrying in 3 s")
                        _status.value = LinkStatus(LinkState.RECONNECTING, targetName, "Connection lost. Retrying…")
                        handler.postDelayed(reconnectRunnable, RECONNECT_MILLIS)
                    } else {
                        _status.value = LinkStatus(LinkState.DISCONNECTED)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                addLog("Could not read the wheel's services (status $status)")
                g.disconnect()
                return
            }
            g.services.forEach { service ->
                addLog("Service ${shortUuid(service.uuid)}: " +
                    service.characteristics.joinToString { shortUuid(it.uuid) })
            }
            // Ask for bigger packets (phone-side setting, not a wheel command).
            handler.post { if (!g.requestMtu(517)) subscribe(g) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (subscribed) return
            addLog("Packet size (MTU) $mtu")
            handler.post { subscribe(g) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                addLog("Wheel refused the data subscription (status $status)")
                return
            }
            addLog("Wheel accepted the data subscription")
            // KingSong wheels wait for a name request before streaming live data.
            if (isKingSong()) {
                handler.postDelayed({ requestName(g) }, 200)
                handler.postDelayed(noDataCheck, 3_000)
            }
            // Inmotion wheels only answer questions: start asking (read-only requests).
            handler.removeCallbacks(pollRunnable)
            handler.postDelayed(pollRunnable, 300)
        }

        // Android 13+
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            onData(value)
        }

        // Android 12 and older
        @Deprecated("Used on Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val value = characteristic.value ?: return
                onData(value)
            }
        }
    }

    /** Turn on notifications for the first known wheel data channel. Listen only. */
    private fun subscribe(g: BluetoothGatt) {
        if (subscribed) return
        subscribed = true
        val channel = KNOWN_DATA_CHANNELS.firstNotNullOfOrNull { (serviceId, charId) ->
            g.getService(serviceId)?.getCharacteristic(charId)
        }
        dataChannel = channel
        if (channel != null) {
            val kind = when {
                channel.uuid == uuid16("ffe1") -> Decoders.Channel.FFE1
                channel.service.uuid == KNOWN_DATA_CHANNELS[1].first -> Decoders.Channel.NORDIC_UART
                else -> Decoders.Channel.OTHER
            }
            writeChannel = if (kind == Decoders.Channel.NORDIC_UART) {
                channel.service.getCharacteristic(NORDIC_UART_WRITE)
            } else {
                channel
            }
            if (decoder == null) {
                // Safe speed: start from what was learned on earlier rides with this wheel,
                // or from Sean's S18 ride for an S18, or learn from scratch.
                val model = SettingsStore.loadModel(targetName)
                    ?: if (targetName.uppercase(Locale.US).contains("S18")) LoadModel.kingSongS18Prior() else LoadModel()
                decoder = Decoders.create(kind, targetName, model)
                addLog(
                    if (decoder != null) "Reading this wheel as: ${decoder?.brand?.ifEmpty { "Begode or Veteran (detecting…)" }}"
                    else "Noobie can't read this wheel's data yet. Raw data only."
                )
            }
        }
        if (channel == null) {
            addLog("No known wheel data channel found. This may not be a supported wheel.")
            _status.value = LinkStatus(LinkState.CONNECTED, targetName, "Connected, but no wheel data channel")
            return
        }
        g.setCharacteristicNotification(channel, true)
        val cccd = channel.getDescriptor(CCCD)
        if (cccd == null) {
            addLog("Data channel ${shortUuid(channel.uuid)} has no notify switch")
            return
        }
        val ok = enableNotify(g, cccd)
        addLog("Listening on ${shortUuid(channel.uuid)}: ${if (ok) "OK" else "FAILED"}")
        _status.value = if (decoder != null) {
            LinkStatus(LinkState.CONNECTED, targetName, "Listening for data")
        } else {
            LinkStatus(
                LinkState.CONNECTED, targetName,
                "Connected, but Noobie can't read this wheel yet",
                supported = false,
            )
        }
    }

    private fun isKingSong(): Boolean =
        dataChannel?.uuid == uuid16("ffe1") && targetName.uppercase(Locale.US).startsWith("KS")

    private fun requestName(g: BluetoothGatt) {
        sendInfoRequest(g, KingSongRequests.nameRequest(), "name request")
    }

    /**
     * The one and only path for sending bytes to a wheel.
     * Blocks anything that is not an exact allow-listed information request.
     */
    private fun sendInfoRequest(g: BluetoothGatt, bytes: ByteArray, what: String) {
        val channel = writeChannel ?: return
        if (!ReadOnlyRequests.isAllowed(bytes)) {
            addLog("BLOCKED (not on the allow-list): ${toHex(bytes)}")
            return
        }
        val ok = writeNoResponse(g, channel, bytes)
        sentCount++
        // Log the first few, then only failures, so regular data requests don't flood the log.
        if (sentCount <= 10 || !ok) addLog("Sent $what ${toHex(bytes)}: ${if (ok) "OK" else "FAILED"}")
    }

    @Suppress("DEPRECATION")
    private fun writeNoResponse(g: BluetoothGatt, channel: BluetoothGattCharacteristic, bytes: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(
                channel, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            channel.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            channel.value = bytes
            g.writeCharacteristic(channel)
        }

    /** Flip the phone-side "notify me" switch. Uses the right call for each Android version. */
    @Suppress("DEPRECATION")
    private fun enableNotify(g: BluetoothGatt, cccd: BluetoothGattDescriptor): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            g.writeDescriptor(cccd)
        }

    // ================= Raw data log =================

    private fun onData(value: ByteArray) {
        _packetCount.value = _packetCount.value + 1
        decoder?.let {
            if (it.decode(value)) {
                // Speed and distance corrected with this wheel's GPS-measured factor (1.0 = none).
                _wheelData.value = it.data.corrected(SettingsStore.settings.value.effectiveSpeedFactor)
            }
        }
        // A short label so the log is easier to read.
        val kind = when {
            value.size >= 17 && value[0] == 0xAA.toByte() && value[1] == 0x55.toByte() ->
                String.format(Locale.US, "KS-%02X", value[16])
            value.size >= 2 && value[0] == 0x55.toByte() && value[1] == 0xAA.toByte() -> "BEGODE"
            value.size >= 3 && value[0] == 0xDC.toByte() && value[1] == 0x5A.toByte() -> "VETERAN"
            value.size >= 5 && value[0] == 0xAA.toByte() && value[1] == 0xAA.toByte() ->
                String.format(Locale.US, "INM-%02X", value[4].toInt() and 0x7F)
            else -> "----"
        }
        addLog("${value.size}B $kind ${toHex(value)}")
    }

    /** Save what the Safe speed model has learned for the connected wheel. */
    fun saveModel() {
        val d = decoder ?: return
        SettingsStore.saveModel(targetName, d.model)
    }

    fun clearLog() {
        synchronized(logLines) { logLines.clear() }
        _log.value = emptyList()
        _packetCount.value = 0
    }

    /** Whole log as text, for copying and pasting into a chat or file. */
    fun logAsText(): String {
        val header = "Noobie.org raw log | wheel: $targetName ($targetAddress) | packets: ${_packetCount.value}\n"
        return header + _log.value.joinToString("\n")
    }

    private fun addLog(text: String) {
        val line = "${timeFormat.format(Date())}  $text"
        synchronized(logLines) {
            logLines.addLast(line)
            while (logLines.size > MAX_LOG_LINES) logLines.removeFirst()
            _log.value = logLines.toList()
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { String.format(Locale.US, "%02X", it) }

    private fun shortUuid(id: UUID): String {
        val text = id.toString()
        return if (text.endsWith("-0000-1000-8000-00805f9b34fb")) text.substring(4, 8) else text
    }
}
