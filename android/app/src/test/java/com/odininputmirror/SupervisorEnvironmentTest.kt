package com.odininputmirror

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.SystemClock
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.BatteryReading
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadBatteries
import com.odininputmirror.data.PadBattery
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.supervisor.MirrorStartAnnouncer
import com.odininputmirror.domain.supervisor.PadAnnouncer
import com.odininputmirror.domain.supervisor.PadPlayer
import com.odininputmirror.domain.supervisor.SupervisorState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** That the service hands the supervisor's calls to the parts of the app they are meant for. */
@RunWith(RobolectricTestRunner::class)
class SupervisorEnvironmentTest {
    private val controller = Robolectric.buildService(InputMirrorSupervisorService::class.java)
    private val context = RuntimeEnvironment.getApplication()
    private val graph = context.appGraph
    private lateinit var env: InputMirrorSupervisorService.Environment

    @Before
    fun create() {
        env = controller.create().get().Environment()
    }

    @After
    fun destroy() {
        controller.destroy()
    }

    @Test
    fun settingsRuntimeAndTheLockComeFromTheSharedGraph() {
        graph.settingsRepository.setMasterEnabled(false)

        assertEquals(false, env.settings().masterEnabled)
        assertEquals(graph.settingsRepository.isSchemaSupported(), env.isSchemaSupported())
        assertEquals(graph.runtimeRepository.getRuntime(), env.runtime())
        val before = env.resetGeneration()
        graph.daemonLock.withLock { graph.daemonLock.markReset() }
        assertEquals(before + 1, env.resetGeneration())
    }

    @Test
    fun theRecordIsReadInTheSeatsTheDaemonReports() {
        startedWith(FIRST, SECOND)
        heartbeat().writeText("${SystemClock.uptimeMillis()}\nprotocol 7\nplayers forward $SECOND $FIRST - -\n")

        assertEquals(SECOND, env.runtime().source)
        assertEquals(listOf(FIRST), env.runtime().startedExtraPads.map { it.source })
    }

    @Test
    fun aMoveThatIsNotDeliveredLeavesTheRecordAlone() {
        startedWith(FIRST, SECOND)
        val before = graph.runtimeRepository.getRuntime()

        // No daemon is reading the control file.
        assertEquals(false, env.applyLiveSettings(env.settings(), ControllerMapping(), emptyMap(), TRADED))

        assertEquals(before, graph.runtimeRepository.getRuntime())
    }

    @Test
    fun aMoveIsRecordedOnceSentAndAPlainChangeMovesNobody() {
        startedWith(FIRST, SECOND)
        val before = graph.runtimeRepository.getRuntime()
        val daemon = ListeningDaemon(graph.processRepository)
        withInGraph("processRepository", daemon) {
            assertEquals(true, env.applyLiveSettings(env.settings(), ControllerMapping(), emptyMap(), null))
            assertEquals(listOf("reload"), daemon.sent)
            assertEquals(before, graph.runtimeRepository.getRuntime())

            assertEquals(true, env.applyLiveSettings(env.settings(), ControllerMapping(), emptyMap(), TRADED))
            assertEquals(listOf("reload", "arrange"), daemon.sent)
            assertEquals(SECOND, graph.runtimeRepository.getRuntime().source)
        }
    }

    // The real one writes to a pipe, which cannot be opened here.
    private class ListeningDaemon(
        real: MirrorProcessRepository,
    ) : MirrorProcessRepository by real {
        val sent = mutableListOf<String>()

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
            extraMappings: Map<Int, ControllerMapping>,
        ) = sent.add("reload")

        override fun arrange(
            seats: MirrorSeats,
            settings: MirrorSettings,
            mapping: ControllerMapping,
            extraMappings: Map<Int, ControllerMapping>,
        ) = sent.add("arrange")
    }

    @Test
    fun everyTableIsBuiltInOneReadOfTheDevices() {
        val devices = CountedReads(graph.inputDeviceRepository)
        withInGraph("inputDeviceRepository", devices) {
            env.tablesFor(emptyList(), FIRST, listOf(ExtraPadSlot(2, SECOND)))
        }
        assertEquals(1, devices.reads)
    }

    private class CountedReads(
        real: InputDeviceRepository,
    ) : InputDeviceRepository by real {
        var reads = 0

        override fun <T> inKnownRead(block: () -> T): T {
            reads++
            return block()
        }
    }

    private fun withInGraph(
        name: String,
        value: Any,
        block: () -> Unit,
    ) {
        val field = InputMirrorGraph::class.java.getDeclaredField(name).apply { isAccessible = true }
        val real = field.get(graph)
        field.set(graph, value)
        try {
            block()
        } finally {
            field.set(graph, real)
        }
    }

    private fun heartbeat() = File(context.filesDir, "input_mirror.heartbeat")

    private fun startedWith(
        first: String,
        second: String,
    ) = graph.runtimeRepository.saveStarted(
        MirrorStartRequest(
            source = first,
            target = "/dev/input/event3",
            sourceGuid = "first",
            targetGuid = "target",
            homeAsBack = false,
            selectR1Home = false,
            extraPads = listOf(ExtraPadSlot(2, second)),
        ),
        startedAt = 1L,
    )

    @Test
    fun theKeptSwitchIsTheGraphs() {
        env.savedSessionChoice = DockController.BuiltIn
        assertEquals(DockController.BuiltIn, graph.sessionChoices.choice)

        graph.sessionChoices.choice = null
        assertNull(env.savedSessionChoice)
    }

    @Test
    fun aProblemStateIsPublishedUntilTheNextGoodOne() {
        env.showState(SupervisorState.Error)
        assertEquals(R.string.notification_forwarding_error_open_the_app, MirrorStateStore.problem.value)

        env.showState(SupervisorState.Active)
        assertNull(MirrorStateStore.problem.value)

        env.showState(SupervisorState.MirrorStartFailed)
        controller.destroy()
        assertNull(MirrorStateStore.problem.value)
    }

    @Test
    fun aPublishReachesTheScreensAndTheTile() {
        val view = SupervisorView(PadMode.TvPad, inDockSession = true, sessionChoice = DockController.BuiltIn)
        val pad = ControllerDevice("8BitDo Pro 2", "/dev/input/event9", "pad", 2)

        env.publish(docked = true, devices = listOf(pad), mirrorRunning = false, supervisor = view)

        val snapshot = checkNotNull(MirrorStateStore.snapshot.value)
        assertEquals(listOf(pad), snapshot.devices)
        assertEquals(true, snapshot.status.docked)
        assertEquals(view, snapshot.status.supervisor)
    }

    @Test
    fun aTickThatDidNotLookKeepsTheControllersShown() {
        val pad = ControllerDevice("8BitDo Pro 2", "/dev/input/event9", "pad", 2)
        env.publish(
            docked = true,
            devices = listOf(pad),
            mirrorRunning = false,
            supervisor = SupervisorView(PadMode.Handheld),
        )

        env.publish(
            docked = false,
            devices = null,
            mirrorRunning = false,
            supervisor = SupervisorView(PadMode.Handheld),
        )
        val snapshot = checkNotNull(MirrorStateStore.snapshot.value)
        assertEquals(listOf(pad), snapshot.devices)
        assertEquals(false, snapshot.status.docked)

        env.publish(
            docked = false,
            devices = emptyList(),
            mirrorRunning = false,
            supervisor = SupervisorView(PadMode.Handheld),
        )
        assertEquals(emptyList<ControllerDevice>(), MirrorStateStore.snapshot.value?.devices)
    }

    @Test
    fun aFailedBluetoothRestartIsPublishedUntilTheServiceGoes() {
        context
            .getSharedPreferences("known_bt_pads", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("pending_enable", true)
            .commit()
        shadowOf(context.getSystemService(BluetoothManager::class.java).adapter).setEnabled(false)

        env.finishPendingBluetoothEnable()
        assertEquals(true, MirrorStateStore.bluetoothRestartFailed.value)

        controller.destroy()
        assertEquals(false, MirrorStateStore.bluetoothRestartFailed.value)
    }

    @Test
    fun extrasProblemsArePublishedUntilTheServiceGoes() {
        // No pack is shipped for the test device, which is a problem of its own.
        env.reconcileExtras(sessionActive = false, settings = MirrorSettings(), nowMs = 0L) { false }
        assertEquals(false, MirrorStateStore.extrasProblems.value.isEmpty())

        controller.destroy()
        assertEquals(true, MirrorStateStore.extrasProblems.value.isEmpty())
    }

    @Test
    fun noticesAreShownAsToasts() {
        ShadowToast.reset()

        env.announce(MirrorStartAnnouncer.Notice.On)
        shadowOf(context.mainLooper).idle()
        assertEquals(context.getString(R.string.mirror_on_notice), ShadowToast.getTextOfLatestToast())

        env.announceNoPad()
        shadowOf(context.mainLooper).idle()
        assertEquals(context.getString(R.string.no_pad_while_docked), ShadowToast.getTextOfLatestToast())

        env.padNotices.announce(
            listOf(PadAnnouncer.Notice.Left("Couch Pad"), PadAnnouncer.Notice.Joined("Blue Xbox", 2)),
        )
        shadowOf(context.mainLooper).idle()
        assertEquals("Couch Pad disconnected\nBlue Xbox connected as Player 2", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun theLogSaysWhatHappenedAndNotWhichController() {
        AppLog.init(File(context.cacheDir, "names-log"))
        AppLog.clear()

        env.padNotices.announce(
            listOf(PadAnnouncer.Notice.Left("Couch Pad"), PadAnnouncer.Notice.Joined("Blue Xbox", 2)),
        )
        shadowOf(context.mainLooper).idle()

        val log = AppLog.read()
        assertTrue(log, "left, joined" in log)
        assertFalse(log, "Couch Pad" in log || "Blue Xbox" in log)
    }

    @Test
    fun playersGoByTheUsersOwnNames() {
        val pad = ControllerDevice("Xbox Wireless Controller", FIRST, "guid", 2, stableId = "uniq/aa")
        context.appGraph.padNames.set("uniq/aa", "Blue Xbox")

        val players =
            env.padNotices.players(
                MirrorSettings(controllerSlotIds = listOf("", "uniq/aa")),
                listOf(pad),
                null,
                emptyList(),
            )

        assertEquals(listOf(PadPlayer("uniq/aa", 2, "Blue Xbox")), players)
    }

    @Test
    fun playersCarryTheirBatteryUntilTheServiceGoes() {
        val pad = ControllerDevice("Xbox Wireless Controller", FIRST, "guid", 2, stableId = "uniq/aa")
        MirrorStateStore.publishBatteries(mapOf("uniq/aa" to PadBattery(15)))

        val players =
            env.padNotices.players(
                MirrorSettings(controllerSlotIds = listOf("", "uniq/aa")),
                listOf(pad),
                null,
                emptyList(),
            )
        assertEquals(listOf(15), players.map { it.battery })

        controller.destroy()
        assertEquals(emptyMap<String, PadBattery>(), MirrorStateStore.batteries.value)
    }

    @Test
    fun aPadIsAskedForItsBatteryOverBluetooth() {
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setEnabled(true)
        val device = adapter.getRemoteDevice("AA:BB:CC:12:34:56")
        shadowOf(device).setType(BluetoothDevice.DEVICE_TYPE_LE)
        shadowOf(device).setConnected(true)
        shadowOf(adapter).setBondedDevices(setOf(device))
        val asked = CountDownLatch(1)
        shadowOf(device).setGattConnectionInterceptor { asked.countDown() }

        val pad = ControllerDevice("Xbox", FIRST, "x", 2, stableId = "uniq/aa:bb:cc:12:34:56")
        env.observed(docked = true, devices = listOf(pad), enumerated = true)

        assertTrue(asked.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun aListedPadIsAskedForItsBatteryAndAgainOnlyDockedWithTheAppOn() {
        val asked = mutableListOf<String>()
        var now = 0L
        val batteries =
            PadBatteries(
                read = { mac -> BatteryReading.Level(80).also { asked += mac } },
                background = { it.run() },
                nowMs = { now },
            )
        val pads =
            listOf(
                ControllerDevice("Retroid", SECOND, "b", 1, isInternal = true, stableId = "uniq/aa:bb:cc:12:34:55"),
                ControllerDevice("Xbox", FIRST, "x", 2, stableId = "uniq/aa:bb:cc:12:34:56"),
            )

        fun look(
            docked: Boolean,
            appOn: Boolean,
            enumerated: Boolean = true,
        ): List<String> {
            graph.settingsRepository.setMasterEnabled(appOn)
            asked.clear()
            now += PadBatteries.KEEP_FRESH_MS
            env.observed(docked, pads, enumerated)
            return asked.toList()
        }
        withInGraph("padBatteries", batteries) {
            // A tick that did not look says nothing about what is connected.
            assertEquals(emptyList<String>(), look(docked = true, appOn = true, enumerated = false))
            val xbox = listOf("AA:BB:CC:12:34:56")
            assertEquals("as it connects", xbox, look(docked = false, appOn = false))
            assertEquals(emptyList<String>(), look(docked = true, appOn = false))
            assertEquals(emptyList<String>(), look(docked = false, appOn = true))
            assertEquals(xbox, look(docked = true, appOn = true))

            look(docked = false, appOn = false, enumerated = false)
            assertEquals("it may have reconnected unseen", xbox, look(docked = false, appOn = false))
        }
    }

    @Test
    fun withNothingToDoThereIsNoTableAndNoAppToReopen() {
        val (mapping, extraMappings) = env.tablesFor(emptyList(), null, emptyList())
        assertEquals(emptyMap<Int, Any>(), extraMappings)
        assertEquals(true, mapping.bindings.isEmpty())
        assertNull(env.pendingReopen)
    }

    private companion object {
        const val FIRST = "/dev/input/event9"
        const val SECOND = "/dev/input/event12"
        val TRADED = MirrorSeats(listOf(ExtraPadSlot(1, SECOND), ExtraPadSlot(2, FIRST)), playerOnePaused = false)
    }
}
