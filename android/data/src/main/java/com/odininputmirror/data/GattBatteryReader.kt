package com.odininputmirror.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Reads the battery level a Bluetooth LE controller reports, over Bluetooth's own battery service.
 *
 * Never through Android's input devices (`InputDevice.getBatteryState`, `dumpsys input`): those ask the
 * kernel while holding the lock all input needs, and a controller that does not answer then stops every
 * controller for seconds.
 */
class GattBatteryReader(
    context: Context,
    private val timeoutMs: Long = TIMEOUT_MS,
) {
    private val appContext = context.applicationContext

    /** Asks the paired controller at [mac]. BLOCKS for up to [timeoutMs]. */
    @SuppressLint("MissingPermission")
    fun read(mac: String): BatteryReading {
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter?.isEnabled != true || !appContext.mayUseBluetooth()) return BatteryReading.Unavailable
        // Empty is also what Bluetooth says when it is too busy to answer, or still starting.
        val paired = adapter.bondedDevices.orEmpty().ifEmpty { return BatteryReading.Unavailable }
        val device = paired.firstOrNull { BondedGamepadReconnecter.normalizeMac(it.address) == mac }
        val type = device?.type
        return when {
            type == BluetoothDevice.DEVICE_TYPE_UNKNOWN -> BatteryReading.Unavailable
            device == null || type !in LOW_ENERGY -> BatteryReading.None
            // One in use by cable: asking would have Bluetooth look for it.
            !isConnected(device) -> BatteryReading.Unavailable
            else -> ask(device)
        }
    }

    @SuppressLint("MissingPermission")
    private fun ask(device: BluetoothDevice): BatteryReading {
        val query = BatteryQuery()
        val gatt =
            device.connectGatt(appContext, false, query, BluetoothDevice.TRANSPORT_LE)
                ?: return BatteryReading.Failed("no connection")
        return try {
            query.answer.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: BatteryReading.Failed("no answer")
        } finally {
            // Only this app's use of the link ends; the controller stays connected.
            query.isOver = true
            gatt.close()
        }
    }

    // Not in the public SDK. Android listed the controller, so it counts as connected when it cannot be told.
    private fun isConnected(device: BluetoothDevice): Boolean =
        runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as? Boolean }
            .getOrNull() ?: true

    private companion object {
        const val TIMEOUT_MS = 10_000L
        val LOW_ENERGY = setOf(BluetoothDevice.DEVICE_TYPE_LE, BluetoothDevice.DEVICE_TYPE_DUAL)
    }
}

/** Connects, finds the battery level and reads it once. Called on Bluetooth's own threads. */
@SuppressLint("MissingPermission")
private class BatteryQuery : BluetoothGattCallback() {
    /** The first answer; later ones do not fit and are dropped. */
    val answer = ArrayBlockingQueue<BatteryReading>(1)

    /** Nobody waits for the answer any more. */
    @Volatile
    var isOver = false

    private fun fail(why: String) {
        answer.offer(BatteryReading.Failed(why))
    }

    override fun onConnectionStateChange(
        gatt: BluetoothGatt,
        status: Int,
        newState: Int,
    ) {
        when {
            // Android still opens a connection it had not registered yet when it was closed.
            isOver -> gatt.close()
            newState == BluetoothProfile.STATE_DISCONNECTED -> fail("disconnected, status $status")
            newState == BluetoothProfile.STATE_CONNECTED && !gatt.discoverServices() -> fail("no service search")
        }
    }

    override fun onServicesDiscovered(
        gatt: BluetoothGatt,
        status: Int,
    ) {
        if (status != BluetoothGatt.GATT_SUCCESS) return fail("service search ended with status $status")
        val level = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
        if (level == null) {
            answer.offer(BatteryReading.None)
        } else if (!gatt.readCharacteristic(level)) {
            fail("read refused")
        }
    }

    // Newer versions of Android call this one through the one that replaced it.
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        val percent = characteristic.value?.firstOrNull()?.toInt()
        if (status == BluetoothGatt.GATT_SUCCESS && percent in PERCENT) {
            answer.offer(BatteryReading.Level(checkNotNull(percent)))
        } else {
            fail("read ended with status $status")
        }
    }

    companion object {
        // Bluetooth's assigned numbers 180F and 2A19.
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        private val PERCENT = 0..100
    }
}
