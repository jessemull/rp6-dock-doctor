package com.odininputmirror.data

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBluetoothGatt
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GattBatteryReaderTest {
    private val context = RuntimeEnvironment.getApplication()
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private val device = adapter.getRemoteDevice(MAC)
    private val level = BluetoothGattCharacteristic(uuid("2a19"), BluetoothGattCharacteristic.PROPERTY_READ, 0)
    private val reader = GattBatteryReader(context)

    @Before
    fun aConnectedLowEnergyPad() {
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(setOf(device))
        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_LE)
        shadowOf(device).setConnected(true)
    }

    private val gatts get() = shadowOf(device).bluetoothGatts

    /** Reads the level while the pad answers as [pad] says, once it has been asked to connect. */
    private fun readWhile(pad: (BluetoothGatt) -> Unit): BatteryReading {
        shadowOf(device).setGattConnectionInterceptor { pad(it) }
        return reader.read(MAC)
    }

    private fun BluetoothGatt.connects(vararg services: BluetoothGattService) {
        services.forEach { shadowOf(this).addDiscoverableService(it) }
        shadowOf(this).notifyConnection(MAC)
    }

    private fun batteryService() =
        BluetoothGattService(uuid("180f"), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(level) }

    /** Connects as a pad whose level is [value]: the fake takes a read, and leaves answering it to the test. */
    @Suppress("DEPRECATION")
    private fun BluetoothGatt.reports(
        value: ByteArray,
        status: Int = BluetoothGatt.GATT_SUCCESS,
    ) {
        // With a value already there the fake answers by itself, and always with success.
        level.value = null
        connects(batteryService())
        level.value = value
        shadowOf(this).gattCallback.onCharacteristicRead(this, level, value, status)
    }

    @Test
    fun `the level is read, and the app lets go of the controller`() {
        assertEquals(BatteryReading.Level(87), readWhile { it.reports(byteArrayOf(87)) })
        assertTrue(shadowOf(gatts.single()).isClosed)
    }

    @Test
    fun `a value that is no percentage, or an error, is a failure`() {
        for ((value, status) in listOf(byteArrayOf(-1) to 0, byteArrayOf() to 0, byteArrayOf(50) to 5)) {
            assertEquals(
                BatteryReading.Failed("read ended with status $status"),
                readWhile { it.reports(value, status) },
            )
        }
    }

    @Test
    fun `a controller without the battery service reports none`() {
        val other = BluetoothGattService(uuid("1812"), BluetoothGattService.SERVICE_TYPE_PRIMARY)

        assertEquals(BatteryReading.None, readWhile { it.connects(other) })
    }

    @Test
    fun `one that does not answer, or drops, is a failure and is let go of`() {
        assertEquals(BatteryReading.Failed("no answer"), GattBatteryReader(context, timeoutMs = 50).read(MAC))

        val dropped =
            readWhile {
                shadowOf(it).gattCallback.onConnectionStateChange(it, 8, BluetoothProfile.STATE_DISCONNECTED)
            }
        assertEquals(BatteryReading.Failed("disconnected, status 8"), dropped)
        assertTrue(gatts.all { shadowOf(it).isClosed })
    }

    @Test
    fun `a classic or unpaired controller is never connected to`() {
        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_CLASSIC)
        assertEquals(BatteryReading.None, reader.read(MAC))

        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_LE)
        shadowOf(adapter).setBondedDevices(setOf(adapter.getRemoteDevice("AA:BB:CC:12:34:57")))
        assertEquals(BatteryReading.None, reader.read(MAC))
        assertTrue(gatts.isEmpty())
    }

    @Test
    fun `Bluetooth not saying what is paired, or what it is, is not taken for no battery`() {
        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        assertEquals(BatteryReading.Unavailable, reader.read(MAC))

        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_LE)
        shadowOf(adapter).setBondedDevices(emptySet())
        assertEquals(BatteryReading.Unavailable, reader.read(MAC))
        assertTrue(gatts.isEmpty())
    }

    @Test
    fun `a search or a read that fails is a failure`() {
        val callback = { gatt: BluetoothGatt -> shadowOf(gatt).gattCallback }
        assertEquals(
            BatteryReading.Failed("no service search"),
            // With no service to find, the fake refuses to search.
            readWhile { callback(it).onConnectionStateChange(it, 0, BluetoothProfile.STATE_CONNECTED) },
        )
        assertEquals(
            BatteryReading.Failed("service search ended with status 129"),
            readWhile { callback(it).onServicesDiscovered(it, 129) },
        )
        val unreadable = BluetoothGattService(uuid("180f"), BluetoothGattService.SERVICE_TYPE_PRIMARY)
        unreadable.addCharacteristic(BluetoothGattCharacteristic(uuid("2a19"), 0, 0))
        assertEquals(BatteryReading.Failed("read refused"), readWhile { it.connects(unreadable) })
        assertTrue(gatts.all { shadowOf(it).isClosed })
    }

    @Test
    fun `a connection that opens after the wait is closed again`() {
        GattBatteryReader(context, timeoutMs = 1).read(MAC)
        // Another object for it, as the first already says it is closed.
        val late = ShadowBluetoothGatt.newInstance(device)

        shadowOf(gatts.single()).gattCallback.onConnectionStateChange(late, 0, BluetoothProfile.STATE_CONNECTED)

        assertTrue(shadowOf(late).isClosed)
    }

    @Test
    fun `nothing is asked over a cable, with Bluetooth off or without permission`() {
        shadowOf(device).setConnected(false)
        assertEquals(BatteryReading.Unavailable, reader.read(MAC))

        shadowOf(device).setConnected(true)
        shadowOf(adapter).setEnabled(false)
        assertEquals(BatteryReading.Unavailable, reader.read(MAC))

        shadowOf(adapter).setEnabled(true)
        shadowOf(context).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(BatteryReading.Unavailable, reader.read(MAC))
        assertTrue(gatts.isEmpty())
    }

    private companion object {
        const val MAC = "AA:BB:CC:12:34:56"

        fun uuid(short: String): UUID = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
    }
}
