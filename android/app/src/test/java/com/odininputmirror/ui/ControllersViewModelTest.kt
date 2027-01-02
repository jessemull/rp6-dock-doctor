package com.odininputmirror.ui

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Looper
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadBattery
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBluetoothAdapter

@RunWith(RobolectricTestRunner::class)
class ControllersViewModelTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)

    private fun viewModel() = ControllersViewModel(context, graph, Dispatchers.Unconfined).also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val slots get() = graph.settingsRepository.getSettings().controllerSlotIds

    @Test
    fun assigningMovingAndClearingASlotIsStored() {
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad("uniq/serial-1", "Pad"))
        idle()
        assertEquals("uniq/serial-1", slots[0])
        assertEquals(
            "Pad",
            viewModel.state.value.rows[0]
                .displayName,
        )

        viewModel.move(0, 1)
        idle()
        assertEquals("uniq/serial-1", slots[1])

        viewModel.clear(1)
        idle()
        assertEquals("", slots[1])
    }

    @Test
    fun aRenamedPadKeepsItsNameInAnySlotUntilItIsUnpaired() {
        ShadowBluetoothAdapter.reset()
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad("uniq/aa:bb:cc:a1:b2:c3", "Pad"))
        idle()

        fun row(index: Int) = viewModel.state.value.rows[index]

        viewModel.padNames.rename(checkNotNull(row(0).rename), " Blue ")
        idle()
        assertEquals("Blue", row(0).displayName)
        assertEquals("Pad", graph.settingsRepository.getSettings().controllerSlotNames[0])
        viewModel.move(0, 1)
        idle()
        assertEquals("Blue", row(1).displayName)

        viewModel.padNames.rename(checkNotNull(row(1).rename), "")
        idle()
        assertEquals("Pad", row(1).displayName)

        viewModel.padNames.rename(checkNotNull(row(1).rename), "Blue")
        context.sendBroadcast(bondChange(BluetoothDevice.BOND_BONDED, BluetoothDevice.BOND_NONE))
        idle()
        assertTrue(graph.padNames.all().isEmpty())
    }

    @Test
    fun batteryLevelsReachTheScreenWithoutAnotherListing() {
        val viewModel = viewModel()

        MirrorStateStore.publishBatteries(mapOf("uniq/aa" to PadBattery(60)))
        idle()
        assertEquals(mapOf("uniq/aa" to PadBattery(60)), viewModel.state.value.batteries)
        MirrorStateStore.publishBatteries(emptyMap())
    }

    @Test
    fun openingBluetoothSettingsClearsTheEarlierFailure() {
        val viewModel = viewModel()
        viewModel.bluetoothSettingsFailed()
        assertEquals(context.getString(R.string.controllers_could_not_open_bluetooth), viewModel.state.value.error)

        viewModel.bluetoothSettingsOpened()

        assertNull(viewModel.state.value.error)
    }

    @Test
    fun unpairingTheOnlyPadClearsItsSlot() {
        ShadowBluetoothAdapter.reset()
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad("uniq/aa:bb:cc:a1:b2:c3", "Pad"))
        idle()

        context.sendBroadcast(bondChange(BluetoothDevice.BOND_BONDED, BluetoothDevice.BOND_NONE))
        idle()

        assertEquals("", slots[0])
        assertEquals(
            "",
            viewModel.state.value.rows[0]
                .stableId,
        )
        assertNull(viewModel.state.value.error)
    }

    private fun pair(vararg macs: String) {
        ShadowBluetoothAdapter.reset()
        val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(macs.map(adapter::getRemoteDevice).toSet())
        shadowOf(context).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT)
    }

    @Test
    fun anUnpairedPadUsedByCableKeepsTheSlotAndNameItIsGivenThen() {
        pair("AA:BB:CC:D4:E5:F6", "AA:BB:CC:A1:B2:C3")
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad(PAD, "Pad"))
        idle()
        assertEquals(setOf("AA:BB:CC:A1:B2:C3"), graph.seenPads.everBonded())

        pair("AA:BB:CC:D4:E5:F6")
        context.sendBroadcast(bondChange(BluetoothDevice.BOND_BONDED, BluetoothDevice.BOND_NONE))
        idle()
        assertEquals("", slots[0])

        val cabled = ControllerDevice("Pad", "/dev/input/event9", "guid", 1, stableId = PAD)
        MirrorStateStore.publish(devices = listOf(cabled), status = graph.getMirrorStatus(running = false))
        idle()
        viewModel.assign(0, cabled)
        idle()
        viewModel.padNames.rename(
            checkNotNull(
                viewModel.state.value.rows[0]
                    .rename,
            ),
            "Blue",
        )
        idle()

        val other = ControllerDevice("Built-in", "/dev/input/event5", "b", 2, isInternal = true)
        MirrorStateStore.publish(devices = listOf(other), status = graph.getMirrorStatus(running = false))
        idle()
        assertEquals(PAD, slots[0])
        assertEquals(mapOf(PAD to "Blue"), graph.padNames.all())
    }

    @Test
    fun slotsSavedWhileTheListIsReadAreNotOverwritten() {
        pair("AA:BB:CC:D4:E5:F6", "AA:BB:CC:A1:B2:C3")
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad(PAD, "Pad"))
        idle()
        pair("AA:BB:CC:D4:E5:F6")

        // As a restored backup does, between this read and the write that clears the slot.
        val restored = listOf("uniq/serial-9", "", "", "")
        var reads = 0
        val real = graph.settingsRepository
        val busy =
            object : MirrorSettingsRepository by real {
                override fun getSettings() =
                    real.getSettings().also {
                        if (reads++ ==
                            0
                        ) {
                            real.setControllerSlotIds(restored, listOf("Other", "", "", ""))
                        }
                    }
            }
        val field = InputMirrorGraph::class.java.getDeclaredField("settingsRepository").apply { isAccessible = true }
        field.set(graph, busy)
        graph.padNames.notifyChanged()
        idle()
        field.set(graph, real)

        assertEquals(restored, slots)
    }

    @Test
    fun aPadNeverPairedKeepsItsSlotOnceUnplugged() {
        ShadowBluetoothAdapter.reset()
        val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setBondedDevices(setOf(adapter.getRemoteDevice("AA:BB:CC:D4:E5:F6")))
        shadowOf(context).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT)
        val viewModel = viewModel()

        viewModel.assign(0, AwayPad("uniq/aa:bb:cc:a1:b2:c3", "USB Pad"))
        idle()

        assertEquals("uniq/aa:bb:cc:a1:b2:c3", slots[0])
    }

    @Test
    fun bluetoothSettingsThatDoNotOpenAreReported() {
        val viewModel = viewModel()
        viewModel.bluetoothSettingsFailed()
        assertTrue(
            viewModel.state.value.error
                .orEmpty()
                .startsWith("Could not open Bluetooth settings"),
        )
    }

    @Test
    fun aFailedBluetoothRestartShowsUntilItIsOver() {
        val viewModel = viewModel()
        MirrorStateStore.publishBluetoothRestartFailed(true)
        idle()
        assertTrue(viewModel.state.value.bluetoothRestartFailed)

        MirrorStateStore.publishBluetoothRestartFailed(false)
        idle()
        assertFalse(viewModel.state.value.bluetoothRestartFailed)
    }

    @Test
    fun aPairingThatFailsKeepsTheSlot() {
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad("uniq/aa:bb:cc:a1:b2:c3", "Pad"))
        idle()

        context.sendBroadcast(bondChange(BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE))
        idle()

        assertEquals("uniq/aa:bb:cc:a1:b2:c3", slots[0])
    }

    @Test
    fun publishedControllersReachTheRows() {
        val viewModel = viewModel()
        viewModel.assign(0, AwayPad("uniq/serial-1", "Pad"))
        idle()
        assertFalse(
            viewModel.state.value.rows[0]
                .connected,
        )

        val pad = ControllerDevice("Pad", "/dev/input/event9", "guid", 1, stableId = "uniq/serial-1")
        MirrorStateStore.publish(devices = listOf(pad), status = graph.getMirrorStatus(running = false))
        idle()
        // Nobody is looking at the screen, so nothing was read for it.
        assertFalse(
            viewModel.state.value.rows[0]
                .connected,
        )

        val screen = CoroutineScope(Dispatchers.Main).launch { viewModel.state.collect {} }
        idle()

        assertTrue(
            viewModel.state.value.rows[0]
                .connected,
        )
        screen.cancel()
    }

    private fun bondChange(
        previous: Int,
        state: Int,
    ) = Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        .putExtra(
            BluetoothDevice.EXTRA_DEVICE,
            android.bluetooth.BluetoothAdapter
                .getDefaultAdapter()
                .getRemoteDevice("AA:BB:CC:A1:B2:C3"),
        ).putExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, previous)
        .putExtra(BluetoothDevice.EXTRA_BOND_STATE, state)

    private companion object {
        const val PAD = "uniq/aa:bb:cc:a1:b2:c3"
    }
}
