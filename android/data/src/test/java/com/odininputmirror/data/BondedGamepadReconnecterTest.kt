package com.odininputmirror.data

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.provider.Settings
import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.usecase.UndoSystemChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowSystemClock
import java.lang.reflect.Proxy
import java.time.Duration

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
        reconnecter.remember(listOf("uniq/aa:bb:cc:12:34:56", "2dc8:301b/name/pad", ""))
        assertEquals(setOf("AA:BB:CC:12:34:56"), prefs.getStringSet("allowlist_macs", null))

        reconnecter.remember(emptyList())
        assertEquals(emptySet<String>(), prefs.getStringSet("allowlist_macs", null))
    }

    @Test
    fun nothingIsBouncedWithoutPermissionAllowlistOrHidState() {
        assertEquals(0, reconnecter.reconnectIfNeeded())

        reconnecter.remember(listOf(PAD))
        shadowOf(context).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(0, reconnecter.reconnectIfNeeded())

        assertTrue(shell.commands.isEmpty())
    }

    @Test
    fun aPadThatDropsAfterBeingSeenBouncesTheAdapterOnce() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))

        link.state = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(0, reconnecter.reconnectIfNeeded())
        link.state = BluetoothProfile.STATE_CONNECTED
        assertEquals(0, reconnecter.reconnectIfNeeded())
        link.state = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(1, reconnectAfterTheWait())
        assertTrue(shell.reads.single().contains("cmd bluetooth_manager disable"))
        // Accepted, not yet on: the flag stays until the adapter reports it.
        assertTrue(prefs.getBoolean("pending_enable", false))
        reconnecter.finishPendingEnable()
        assertTrue(!prefs.contains("pending_enable"))
        assertEquals(0, reconnecter.reconnectIfNeeded())
        assertEquals(1, shell.reads.size)
    }

    @Test
    fun aBounceThatDidNotFinishLeavesTheEnablePending() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(0, reconnectAfterTheWait())

        assertTrue(prefs.getBoolean("pending_enable", false))
        assertTrue(reconnecter.restartFailed)
    }

    @Test
    fun aBounceWhoseEnableFailsLeavesTheEnablePending() {
        val link = hidLink()
        // Run the real script, with `cmd` refusing the enable.
        shell.readResult = { script ->
            val fake = "cmd() { [ \"\$2\" != enable ]; }; sleep() { :; }; "
            ProcessBuilder("/bin/sh", "-c", fake + script)
                .start()
                .inputStream
                .bufferedReader()
                .readText()
        }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(0, reconnectAfterTheWait())

        assertTrue(prefs.getBoolean("pending_enable", false))
        assertTrue(reconnecter.restartFailed)
    }

    @Test
    fun endingTheDockSessionForgetsWhichPadsWereSeen() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()

        reconnecter.endDockSession()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(0, reconnectAfterTheWait())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun aRestartedProcessDoesNotGetAFreshBounceAllowance() {
        val link = hidLink()
        prefs
            .edit()
            .putInt("bounces_this_boot", BluetoothBouncePolicy.MAX_BOUNCES_PER_BOOT)
            .putInt("bounce_boot_count", bootCount())
            .commit()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(0, reconnectAfterTheWait())

        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun theReportDoesNotShowAnEarlierBootsBounces() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 5)
        prefs
            .edit()
            .putInt("bounces_this_boot", 3)
            .putLong("bounce_last_attempt_elapsed", 5_000_000L)
            .putInt("bounce_boot_count", bootCount() - 1)
            .commit()

        val summary = BondedGamepadReconnecter(context, shell).bounceSummary()

        assertTrue(summary, summary.startsWith("Bounces this boot: 0, last bounce: never"))
    }

    @Test
    fun aSecondPadThatIsUpOrComingUpStopsTheBounce() {
        listOf(BluetoothProfile.STATE_CONNECTED, BluetoothProfile.STATE_CONNECTING).forEach { otherState ->
            val link = hidLink()
            shadowOf(adapter.getRemoteDevice(OTHER_MAC)).setBondState(BluetoothDevice.BOND_BONDED)
            val subject = BondedGamepadReconnecter(context, shell)
            subject.remember(listOf(PAD, "uniq/$OTHER_MAC"))
            link.state = BluetoothProfile.STATE_CONNECTED
            subject.reconnectIfNeeded()
            link.state = BluetoothProfile.STATE_DISCONNECTED
            link.states[OTHER_MAC] = otherState

            assertEquals("state $otherState", 0, reconnectAfterTheWait(subject))
            assertTrue("state $otherState", shell.reads.isEmpty())
        }
    }

    @Test
    fun aPadThatIsSwitchedOffCausesOneRestartUntilItConnectsAgain() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(1, reconnectAfterTheWait())

        repeat(3) {
            ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
            assertEquals(0, reconnectAfterTheWait())
        }

        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(1, reconnectAfterTheWait())
        assertEquals(2, shell.reads.size)
    }

    @Test
    fun aFailedRestartIsSaidUntilThePadIsBackOrTheNextDock() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnectAfterTheWait()
        assertTrue(reconnecter.restartFailed)
        // Bluetooth never went off, so it being on now is not a restart.
        reconnecter.finishPendingEnable()
        assertTrue(reconnecter.restartFailed)

        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        assertFalse(reconnecter.restartFailed)

        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnectAfterTheWait()
        reconnecter.endDockSession()
        assertTrue(reconnecter.restartFailed)
        reconnecter.reconnectIfNeeded()
        assertFalse(reconnecter.restartFailed)
    }

    @Test
    fun turningRestartingOffDropsAFailureWithBluetoothOn() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnectAfterTheWait()
        reconnecter.finishPendingEnable()
        assertTrue(reconnecter.restartFailed)

        reconnecter.dismissRestartFailure()

        assertFalse(reconnecter.restartFailed)
    }

    @Test
    fun turningRestartingOffStillSaysSoWhileBluetoothIsOff() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)
        reconnecter.finishPendingEnable()

        reconnecter.dismissRestartFailure()

        assertTrue(reconnecter.restartFailed)
    }

    @Test
    fun aPadUnpairedWhileDownCausesNoRestart() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnecter.reconnectIfNeeded()

        shadowOf(adapter.getRemoteDevice(PAD_MAC)).setBondState(BluetoothDevice.BOND_NONE)
        assertEquals(0, reconnectAfterTheWait())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun turnOffClearsTheFailureOnceBluetoothIsBack() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)
        reconnecter.finishPendingEnable()
        assertTrue(reconnecter.restartFailed)

        shadowOf(adapter).setEnabled(true)
        reconnecter.completePendingEnable()
        assertFalse(reconnecter.restartFailed)
    }

    @Test
    fun aPadThatComesBackByItselfCausesNoRestart() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        repeat(3) {
            link.state = BluetoothProfile.STATE_CONNECTED
            reconnecter.reconnectIfNeeded()
            link.state = BluetoothProfile.STATE_DISCONNECTED
            reconnecter.reconnectIfNeeded()
            ShadowSystemClock.advanceBy(Duration.ofMillis(BluetoothBouncePolicy.DROP_CONFIRM_MS - 1))
            reconnecter.reconnectIfNeeded()
        }

        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun aPadBeingPlayedStopsTheRestartWithoutASlotOfItsOwn() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        shadowOf(adapter.getRemoteDevice(OTHER_MAC)).setBondState(BluetoothDevice.BOND_BONDED)
        val played = listOf("uniq/$OTHER_MAC")
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded(played)

        link.states[PAD_MAC] = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(0, reconnectAfterTheWait(inUse = played))

        // Its own drop is not a reason to restart.
        reconnecter.endDockSession()
        link.states[PAD_MAC] = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded(played)
        link.states[OTHER_MAC] = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(0, reconnectAfterTheWait(inUse = played))
        assertTrue(shell.reads.isEmpty())

        // The assigned pad's still is, once nothing else is connected.
        link.states[PAD_MAC] = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(1, reconnectAfterTheWait(inUse = played))
    }

    @Test
    fun aControllerNothingKnowsAboutStopsTheRestart() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        link.connected += OTHER_MAC

        assertEquals(0, reconnectAfterTheWait())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun aDropWaitsForEveryKindOfAudioToDisconnect() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        listOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
            BluetoothProfile.HEARING_AID,
            BluetoothProfile.LE_AUDIO,
        ).forEach { profile ->
            shadowOf(adapter).setProfileConnectionState(profile, BluetoothProfile.STATE_CONNECTED)
            assertEquals("profile $profile", 0, reconnectAfterTheWait())
            shadowOf(adapter).setProfileConnectionState(profile, BluetoothProfile.STATE_DISCONNECTED)
        }
        assertTrue(shell.reads.isEmpty())
        assertEquals(0, prefs.getInt("bounces_this_boot", 0))

        assertEquals("it went just now", 0, reconnecter.reconnectIfNeeded())
        assertEquals(1, reconnectAfterTheWait())
    }

    @Test
    fun headphonesThatDropWithThePadGetTheSameWait() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        shadowOf(adapter).setProfileConnectionState(BluetoothProfile.A2DP, BluetoothProfile.STATE_CONNECTED)
        reconnecter.reconnectIfNeeded()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(6))
        reconnecter.reconnectIfNeeded()
        shadowOf(adapter).setProfileConnectionState(BluetoothProfile.A2DP, BluetoothProfile.STATE_DISCONNECTED)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(7))
        assertEquals("the pad's wait is over, theirs is not", 0, reconnecter.reconnectIfNeeded())
        ShadowSystemClock.advanceBy(Duration.ofSeconds(6))
        assertEquals(1, reconnecter.reconnectIfNeeded())
    }

    @Test
    fun leAudioThatOnlyTheAudioSystemListsHoldsTheRestart() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED

        for (type in listOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
            audio.setOutputDevices(listOf(AudioDeviceInfoBuilder.newBuilder().setType(type).build()))
            assertEquals("type $type", 0, reconnectAfterTheWait())
        }
        val builtIn = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()
        audio.setOutputDevices(listOf(builtIn))
        assertEquals(1, reconnectAfterTheWait())
    }

    @Test
    fun aGapInWatchingStartsTheWaitAgain() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnecter.reconnectIfNeeded()

        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))

        assertEquals(1, reconnectAfterTheWait())
    }

    @Test
    fun aFailedRestartIsForgottenWhenThePadIsBackWhileNothingLooksToRestart() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnectAfterTheWait()
        assertTrue(reconnecter.restartFailed)

        link.connected += PAD_MAC
        reconnecter.finishPendingEnable()

        assertFalse(reconnecter.restartFailed)
    }

    @Test
    fun aPadThatHasBeenDownLongerDoesNotCutShortAnothersWait() {
        val link = twoSeenPads()
        link.states[PAD_MAC] = BluetoothProfile.STATE_DISCONNECTED
        assertEquals(0, reconnectAfterTheWait())

        link.states[OTHER_MAC] = BluetoothProfile.STATE_DISCONNECTED

        assertEquals(2, reconnectAfterTheWait())
        assertEquals(1, shell.reads.size)
    }

    @Test
    fun aPadTakenOffItsSlotWhileDownCausesNoRestart() {
        val link = twoSeenPads()
        link.states[PAD_MAC] = BluetoothProfile.STATE_DISCONNECTED
        link.states[OTHER_MAC] = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()

        reconnecter.remember(listOf("uniq/$OTHER_MAC"))
        link.states[OTHER_MAC] = BluetoothProfile.STATE_CONNECTING
        reconnecter.reconnectIfNeeded()
        link.states[OTHER_MAC] = BluetoothProfile.STATE_DISCONNECTED
        reconnecter.endDockSession()

        assertEquals(0, reconnectAfterTheWait())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun turningBluetoothOffOrAnUnreadableStateStartsTheWaitAgain() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        val almost = Duration.ofMillis(BluetoothBouncePolicy.DROP_CONFIRM_MS - 1)

        reconnecter.reconnectIfNeeded()
        ShadowSystemClock.advanceBy(almost)
        shadowOf(adapter).setEnabled(false)
        reconnecter.reconnectIfNeeded()
        shadowOf(adapter).setEnabled(true)
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))
        assertEquals(0, reconnecter.reconnectIfNeeded())

        ShadowSystemClock.advanceBy(almost)
        link.unreadable = true
        reconnecter.reconnectIfNeeded()
        link.unreadable = false
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))
        assertEquals(0, reconnecter.reconnectIfNeeded())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun aListOfConnectedControllersThatCannotBeReadStopsTheRestart() {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        link.listFails = true

        assertEquals(0, reconnectAfterTheWait())
        assertTrue(shell.reads.isEmpty())
    }

    @Test
    fun turnOffDropsAFailureWithNothingLeftToFinish() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        reconnectAfterTheWait()
        reconnecter.finishPendingEnable()
        assertTrue(reconnecter.restartFailed)

        reconnecter.completePendingEnable()

        assertFalse(reconnecter.restartFailed)
    }

    private fun twoSeenPads(): HidLink {
        val link = hidLink()
        shell.readResult = { "bounce-done" }
        shadowOf(adapter.getRemoteDevice(OTHER_MAC)).setBondState(BluetoothDevice.BOND_BONDED)
        reconnecter.remember(listOf(PAD, "uniq/$OTHER_MAC"))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        return link
    }

    /** What the reconnecter does once a pad found disconnected now has stayed so for the whole wait. */
    private fun reconnectAfterTheWait(
        subject: BondedGamepadReconnecter = reconnecter,
        inUse: List<String> = emptyList(),
    ): Int {
        assertEquals(0, subject.reconnectIfNeeded(inUse))
        ShadowSystemClock.advanceBy(Duration.ofMillis(BluetoothBouncePolicy.DROP_CONFIRM_MS))
        return subject.reconnectIfNeeded(inUse)
    }

    private fun bootCount(): Int =
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.BOOT_COUNT,
            BluetoothBouncePolicy.UNKNOWN_BOOT,
        )

    @Test
    fun nothingIsBouncedWhileTheAdapterIsOff() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.state = BluetoothProfile.STATE_CONNECTED
        reconnecter.reconnectIfNeeded()
        link.state = BluetoothProfile.STATE_DISCONNECTED
        shadowOf(adapter).setEnabled(false)

        assertEquals(0, reconnectAfterTheWait())

        assertTrue(shell.commands.isEmpty())
    }

    // Every question is a call into the Bluetooth process, asked every few seconds all through a game.
    @Test
    fun aPadOnTheConnectedListIsNotAskedAboutAgain() {
        val link = hidLink()
        reconnecter.remember(listOf(PAD))
        link.connected += PAD_MAC

        reconnecter.reconnectIfNeeded()
        assertEquals(0, link.stateReads)

        link.connected.clear()
        reconnecter.reconnectIfNeeded()
        assertEquals(1, link.stateReads)
    }

    /** The HID Host profile, reporting [HidLink.state] for the one bonded pad. */
    private fun hidLink(): HidLink {
        // No bounce is attempted in the first moments after boot.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        val link = HidLink()
        val proxy =
            Proxy.newProxyInstance(
                BluetoothProfile::class.java.classLoader,
                arrayOf(BluetoothProfile::class.java),
            ) { self, method, args ->
                when (method.name) {
                    "getConnectionState" -> {
                        link.stateReads++
                        check(!link.unreadable)
                        link.states[(args[0] as BluetoothDevice).address] ?: link.state
                    }
                    "getConnectedDevices" -> {
                        check(!link.listFails)
                        link.connected.map { adapter.getRemoteDevice(it) }
                    }
                    // Closing a profile proxy compares it with the one that is bound.
                    "equals" -> args[0] === self
                    else -> null
                }
            } as BluetoothProfile
        shadowOf(adapter).setProfileProxy(PROFILE_HID_HOST, proxy)
        shadowOf(adapter.getRemoteDevice(PAD_MAC)).setBondState(BluetoothDevice.BOND_BONDED)
        return link
    }

    private class HidLink {
        var state = BluetoothProfile.STATE_DISCONNECTED
        var unreadable = false
        var listFails = false
        var stateReads = 0

        // Overrides [state] for one address.
        val states = mutableMapOf<String, Int>()

        // What the profile lists as connected, whether or not the app knows of it.
        val connected = mutableSetOf<String>()
    }

    @Test
    fun anInterruptedBounceTurnsBluetoothBackOn() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)

        reconnecter.finishPendingEnable()

        assertEquals(listOf("cmd bluetooth_manager enable"), shell.executed)
        assertTrue(prefs.getBoolean("pending_enable", false))
        assertTrue(reconnecter.restartFailed)

        shadowOf(adapter).setEnabled(true)
        reconnecter.finishPendingEnable()
        assertTrue(!prefs.contains("pending_enable"))
        assertFalse(reconnecter.restartFailed)
    }

    @Test
    fun turnOffReportsWhatBecameOfAPendingEnable() {
        assertEquals(UndoSystemChanges.BluetoothOutcome.NothingPending, reconnecter.completePendingEnable())

        prefs.edit().putBoolean("pending_enable", true).commit()
        assertEquals(UndoSystemChanges.BluetoothOutcome.Enabled, reconnecter.completePendingEnable())
        assertTrue(shell.executed.isEmpty())
    }

    @Test
    fun turnOffEnablesBluetoothAndSaysSo() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)
        shell.onExec = { shadowOf(adapter).setEnabled(true) }

        assertEquals(UndoSystemChanges.BluetoothOutcome.Enabled, reconnecter.completePendingEnable())

        assertEquals(listOf("cmd bluetooth_manager enable"), shell.executed)
        assertTrue(!prefs.contains("pending_enable"))
    }

    @Test
    fun turnOffSaysWhenBluetoothStaysOff() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)
        shell.deliver = false
        // The wait is measured on the system clock, which a test has to move itself.
        shell.onExec = { ShadowSystemClock.advanceBy(Duration.ofMinutes(1)) }

        assertEquals(UndoSystemChanges.BluetoothOutcome.StillOff, reconnecter.completePendingEnable())

        assertTrue(prefs.getBoolean("pending_enable", false))
    }

    @Test
    fun theEnableIsNotRepeatedStraightAway() {
        prefs.edit().putBoolean("pending_enable", true).commit()
        shadowOf(adapter).setEnabled(false)
        shell.deliver = false
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))

        reconnecter.finishPendingEnable()
        reconnecter.finishPendingEnable()

        assertEquals(1, shell.executed.size)
    }

    @Test
    fun pairedPadsAreReadOnlyWhenAndroidCanSayWhichThereAre() {
        assertEquals(null, reconnecter.bondedMacs())
        shadowOf(adapter).setBondedDevices(setOf(adapter.getRemoteDevice(PAD_MAC)))
        assertEquals(setOf(PAD_MAC), reconnecter.bondedMacs())

        shadowOf(adapter).setEnabled(false)
        assertEquals(null, reconnecter.bondedMacs())
        shadowOf(adapter).setEnabled(true)
        shadowOf(context).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(null, reconnecter.bondedMacs())
    }

    @Test
    fun forgettingThePadsKeepsTheBounceCount() {
        prefs.edit().putInt("bounces_this_boot", 2).commit()
        reconnecter.remember(listOf(PAD))

        reconnecter.forgetPads()

        assertTrue(!prefs.contains("allowlist_macs"))
        assertEquals(2, prefs.getInt("bounces_this_boot", 0))
    }

    @Test
    fun closingReleasesTheHidProfileOnce() {
        hidLink()
        reconnecter.remember(listOf(PAD))
        reconnecter.reconnectIfNeeded()
        shadowOf(Looper.getMainLooper()).idle()
        val profiles = shadowOf(adapter)
        assertTrue(profiles.hasActiveProfileProxy(PROFILE_HID_HOST))

        reconnecter.close()
        reconnecter.close()

        assertTrue(!profiles.hasActiveProfileProxy(PROFILE_HID_HOST))
    }

    private companion object {
        const val PAD_MAC = "AA:BB:CC:12:34:56"
        const val PAD = "uniq/aa:bb:cc:12:34:56"
        const val OTHER_MAC = "AA:BB:CC:65:43:21"
        const val PROFILE_HID_HOST = 4
    }
}
