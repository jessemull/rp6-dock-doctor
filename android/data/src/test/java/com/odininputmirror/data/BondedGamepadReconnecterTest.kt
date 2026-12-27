package com.odininputmirror.data

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.usecase.UndoSystemChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BondedGamepadReconnecterTest {
    private val context = RuntimeEnvironment.getApplication()
    private val shell = RecordingShell()
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private val prefs = context.getSharedPreferences("known_bt_pads", Context.MODE_PRIVATE)
    private val reconnecter = BondedGamepadReconnecter(context, shell)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
    }

    @Test
    fun rememberKeepsOnlyAddressesAndAnEmptyListClearsIt() {
        reconnecter.remember(listOf("uniq/e4:17:d8:12:34:56", "2dc8:301b/name/pad", ""))
        assertEquals(setOf("E4:17:D8:12:34:56"), prefs.getStringSet("allowlist_macs", null))

        reconnecter.remember(emptyList())
        assertEquals(emptySet<String>(), prefs.getStringSet("allowlist_macs", null))
    }

    @Test
    fun nothingIsBouncedWithoutPermissionAllowlistOrHidState() {
        assertEquals(0, reconnecter.reconnectIfNeeded())

        reconnecter.remember(listOf("uniq/e4:17:d8:12:34:56"))
        shadowOf(context).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(0, reconnecter.reconnectIfNeeded())

        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun anInterruptedBounceTurnsBluetoothBackOn() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)

        reconnecter.finishPendingEnable()

        assertEquals(listOf("cmd bluetooth_manager enable"), shell.executed)
        assertTrue(prefs.getBoolean("pending_enable", false))

        shadowOf(adapter).setEnabled(true)
        reconnecter.finishPendingEnable()
        assertTrue(!prefs.contains("pending_enable"))
    }

    @Test
    fun turnOffReportsWhatBecameOfAPendingEnable() {
        assertEquals(UndoSystemChanges.BluetoothOutcome.NothingPending, reconnecter.completePendingEnable())

        prefs.edit().putBoolean("pending_enable", true).commit()
        assertEquals(UndoSystemChanges.BluetoothOutcome.Enabled, reconnecter.completePendingEnable())
        assertTrue(shell.executed.isEmpty())
    }
}
