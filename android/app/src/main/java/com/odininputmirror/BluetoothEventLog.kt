package com.odininputmirror

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.odininputmirror.data.AppLog

/**
 * Writes what Android announces about Bluetooth into the app's log: links made and lost, pairing,
 * and each pad's controller connection. A pad that will not come back can then be told apart: no
 * link at all, a link that drops, or a link that never becomes a controller. Read only; nothing here
 * changes a connection. Addresses are masked as everywhere else in the log.
 */
internal class BluetoothEventLog : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val device =
            IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        // Phones, headphones and watches are none of this app's business.
        if (device != null && !isController(device)) return
        val numbers =
            NUMBER_EXTRAS
                .filter { intent.hasExtra(it) }
                .map { it.substringAfterLast('.') to intent.getIntExtra(it, -1) }
                .sortedBy { it.first }
        AppLog.later(TAG, line(intent.action.orEmpty(), device?.address, numbers))
    }

    // Unknown is kept: a pad whose class cannot be read is exactly the one worth seeing.
    private fun isController(device: BluetoothDevice): Boolean {
        val major =
            try {
                device.bluetoothClass?.majorDeviceClass
            } catch (e: SecurityException) {
                AppLog.w(TAG, "Could not read a device's kind", e)
                null
            }
        return major == null ||
            major == BluetoothClass.Device.Major.PERIPHERAL ||
            major == BluetoothClass.Device.Major.UNCATEGORIZED
    }

    companion object {
        private const val TAG = "Bluetooth"

        // Not in the public SDK: the controller (HID host) profile's own announcement.
        private const val HID_STATE_CHANGED =
            "android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED"

        // The last two are not in the public SDK; they say why and how a link was lost.
        private val NUMBER_EXTRAS =
            listOf(
                BluetoothAdapter.EXTRA_STATE,
                BluetoothAdapter.EXTRA_PREVIOUS_STATE,
                BluetoothProfile.EXTRA_STATE,
                BluetoothProfile.EXTRA_PREVIOUS_STATE,
                BluetoothDevice.EXTRA_BOND_STATE,
                BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                "android.bluetooth.device.extra.REASON",
                "android.bluetooth.device.extra.TRANSPORT",
            )

        fun line(
            action: String,
            address: String?,
            numbers: List<Pair<String, Int>>,
        ): String {
            val parts = mutableListOf(action.removePrefix("android.bluetooth."))
            address?.let { parts += maskUniqIds("uniq/${it.lowercase()}") }
            parts += numbers.map { (name, value) -> "$name=$value" }
            return parts.joinToString(" ")
        }

        fun register(context: Context) {
            val filter =
                IntentFilter().apply {
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECT_REQUESTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                    addAction(HID_STATE_CHANGED)
                }
            // Exported: these come from the Bluetooth app, not from the system process. All are
            // protected broadcasts, so no other app can send them.
            runCatching {
                ContextCompat.registerReceiver(context, BluetoothEventLog(), filter, ContextCompat.RECEIVER_EXPORTED)
            }.onFailure { AppLog.w(TAG, "Could not listen for Bluetooth events", it) }
        }
    }
}
