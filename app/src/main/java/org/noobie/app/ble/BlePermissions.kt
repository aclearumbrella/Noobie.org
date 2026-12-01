package org.noobie.app.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Which permissions Android asks the rider for.
 * Android 12+ (API 31): "Nearby devices" (scan + connect).
 * Android 8-11: location, because older Android ties Bluetooth scanning to location.
 * Android 13+ (API 33): notifications, so the "riding" notification can show
 *   (optional: Noobie still works without it).
 */
object BlePermissions {

    /** Required to find and connect to a wheel. */
    fun needed(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** Optional: lets the riding notification show. */
    fun optional(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyArray()
        }

    fun hasAll(context: Context): Boolean =
        needed().all { granted(context, it) }

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
