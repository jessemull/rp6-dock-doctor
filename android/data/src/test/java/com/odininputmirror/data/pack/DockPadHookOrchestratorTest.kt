package com.odininputmirror.data.pack

import com.odininputmirror.data.ExtrasKeeper
import com.odininputmirror.data.InputMirrorFiles
import com.odininputmirror.data.MirrorShell
import com.odininputmirror.data.restoreSavedExtras
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.supervisor.DockSessionEnd
import com.odininputmirror.domain.supervisor.DockSessionStart
import com.odininputmirror.domain.usecase.UndoSystemChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class DockPadHookOrchestratorTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val shell = DeviceShell()
    private lateinit var store: SystemExtrasRestoreStore
    private val notices = mutableListOf<String>()
    private var stops = 0

    @Before
    fun setUp() {
        HookEventLog.clear()
        store = SystemExtrasRestoreStore(temp.newFile("baselines.json"))
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        notices.clear()
        stops = 0
    }

    @Test
    fun aDockAppliesAnEnabledExtraAndUndockPutsItBack() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        orchestrator.start(DockSessionStart.Docked, extrasOn())

        assertEquals("1", shell.props["persist.sys.retroid.gamepad_takeover"])
        assertTrue("gamepad_takeover" in store.trackedExtraIds())

        orchestrator.end(DockSessionEnd.Undocked, extrasOn())

        assertEquals("0", shell.props["persist.sys.retroid.gamepad_takeover"])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun theInstalledAppsAreListedOnlyWhenADockOrUndockWillCloseSome() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        orchestrator.onDockSessionStarted(DockSessionStart.Docked, extrasOn())
        orchestrator.onDockSessionEnded(DockSessionEnd.Undocked, extrasOn())
        val closesAnApp = extrasOn().copy(hookPackageNames = listOf("com.example.emu"))
        DockSessionStart.entries.filter { it != DockSessionStart.Docked }.forEach {
            orchestrator.onDockSessionStarted(it, closesAnApp)
        }
        orchestrator.onDockSessionEnded(DockSessionEnd.TurnedOff, closesAnApp)
        assertEquals(0, appListings)

        orchestrator.onDockSessionStarted(DockSessionStart.Docked, closesAnApp)
        orchestrator.onDockSessionEnded(DockSessionEnd.Undocked, closesAnApp)

        assertEquals(2, appListings)
    }

    // Both copies of the old value have to be safe on disk before the dock changes anything.
    @Test
    fun theSavedValuesAreFlushedBeforeTheDockWritesAnything() {
        val writesAtEachFlush = mutableListOf<Int>()
        store =
            SystemExtrasRestoreStore(temp.newFile("flushed.json"), temp.newFile("flushed.restore")) {
                writesAtEachFlush += shell.commands.count { it.startsWith("setprop") }
            }

        orchestrator("Retroid Pocket 6").start(DockSessionStart.Docked, extrasOn())

        assertEquals(listOf(0, 0), writesAtEachFlush.take(2))
        assertEquals("1", shell.props["persist.sys.retroid.gamepad_takeover"])
    }

    @Test
    fun aFailedRestoreOnUndockIsReportedOnce() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        orchestrator.start(DockSessionStart.Docked, extrasOn())
        notices.clear()
        shell.delivers = false

        orchestrator.end(DockSessionEnd.Undocked, extrasOn())
        orchestrator.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 1_000)

        assertEquals(1, notices.count { it == DockPadHookOrchestrator.PackProblem.RestoreFailed.toString() })
    }

    @Test
    fun aRestoreThatWorksOrATurnOffPostsNoRestoreNotice() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        val failed = DockPadHookOrchestrator.PackProblem.RestoreFailed.toString()
        orchestrator.start(DockSessionStart.Docked, extrasOn())
        orchestrator.end(DockSessionEnd.Undocked, extrasOn())
        orchestrator.start(DockSessionStart.Docked, extrasOn())
        shell.delivers = false
        orchestrator.end(DockSessionEnd.TurnedOff, extrasOn())

        assertTrue(failed !in notices)
    }

    @Test
    fun undockRestoresATrackedExtraWhenTheDevicePackCannotLoad() {
        orchestrator("Retroid Pocket 6").start(DockSessionStart.Docked, extrasOn())
        assertEquals("1", shell.props["persist.sys.retroid.gamepad_takeover"])

        orchestrator("Pixel").end(DockSessionEnd.Undocked, extrasOn())

        assertEquals("0", shell.props["persist.sys.retroid.gamepad_takeover"])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun reconcileRestoresLeftoverExtrasWhenNoSessionIsActive() {
        orchestrator("Retroid Pocket 6").start(DockSessionStart.Docked, extrasOn())

        orchestrator("Retroid Pocket 6").reconcile(sessionActive = false, settings = extrasOn(), nowMs = 1_000)

        assertEquals("0", shell.props["persist.sys.retroid.gamepad_takeover"])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun aMissingPackIsReported() {
        val orchestrator = orchestrator("Pixel")
        assertEquals(listOf(DockPadHookOrchestrator.PackProblem.NoPackForModel.toString()), notices)
        assertEquals(listOf(DockPadHookOrchestrator.PackProblem.NoPackForModel), orchestrator.currentProblems())
    }

    @Test
    fun aFailedRestoreStaysAProblemUntilItWorks() {
        val failed = listOf(DockPadHookOrchestrator.PackProblem.RestoreFailed)
        val docked = orchestrator("Retroid Pocket 6")
        docked.start(DockSessionStart.Docked, extrasOn())
        docked.reconcile(sessionActive = true, settings = extrasOn(), nowMs = 1_000)
        assertTrue(docked.currentProblems().isEmpty())

        shell.delivers = false
        docked.end(DockSessionEnd.Undocked, extrasOn())
        assertEquals(failed, docked.currentProblems())

        // Docked again, the extras are meant to be applied, so nothing is wrong.
        shell.delivers = true
        docked.start(DockSessionStart.Docked, extrasOn())
        assertTrue(docked.currentProblems().isEmpty())
        shell.delivers = false
        docked.end(DockSessionEnd.Undocked, extrasOn())

        // A new process finds the saved values, not the notification.
        val restarted = orchestrator("Retroid Pocket 6")
        restarted.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 1_000)
        assertEquals(failed, restarted.currentProblems())

        shell.delivers = true
        restarted.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 100_000)
        assertTrue(restarted.currentProblems().isEmpty())
    }

    @Test
    fun anExtraThatWillNotGoBackWhileDockedIsAProblemUntilItDoes() {
        val docked = orchestrator("Retroid Pocket 6")
        docked.start(DockSessionStart.Docked, extrasOn())
        val off = extrasOn().copy(enabledSystemExtraIds = emptyList())

        shell.delivers = false
        docked.reconcile(sessionActive = true, settings = off, nowMs = 1_000)
        assertEquals(listOf(DockPadHookOrchestrator.PackProblem.RestoreFailedWhileDocked), docked.currentProblems())

        shell.delivers = true
        docked.reconcile(sessionActive = true, settings = off, nowMs = 61_000)
        assertTrue(docked.currentProblems().isEmpty())
    }

    @Test
    fun savedExtrasAreWrittenBackForTurnOffWithoutADevicePack() {
        orchestrator("Retroid Pocket 6").start(DockSessionStart.Docked, extrasOn())

        val outcome = restoreSavedExtras(orchestrator("Pixel"))

        assertEquals(UndoSystemChanges.ExtrasOutcome.Restored, outcome)
        assertEquals("0", shell.props["persist.sys.retroid.gamepad_takeover"])
        assertEquals(UndoSystemChanges.ExtrasOutcome.NothingSaved, restoreSavedExtras(orchestrator("Pixel")))
    }

    @Test
    fun turnOffSaysWhenTheSavedValuesCouldNotBeLoaded() {
        val file = temp.newFile("corrupt.json").apply { writeText("not json") }
        store = SystemExtrasRestoreStore(file)

        val outcome = restoreSavedExtras(orchestrator("Retroid Pocket 6"))

        assertEquals(UndoSystemChanges.ExtrasOutcome.NotLoaded(checkNotNull(store.loadProblem())), outcome)
    }

    @Test
    fun reconcileLeavesExtrasAloneDuringASession() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        orchestrator.start(DockSessionStart.Docked, extrasOn())

        orchestrator.reconcile(sessionActive = true, settings = extrasOn(), nowMs = 1_000)

        assertEquals("1", shell.props["persist.sys.retroid.gamepad_takeover"])
    }

    @Test
    fun aFailedReconcileIsRetriedOnlyAfterTheBackoff() {
        val orchestrator = orchestrator("Retroid Pocket 6")
        orchestrator.start(DockSessionStart.Docked, extrasOn())
        shell.delivers = false
        orchestrator.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 1_000)
        shell.delivers = true

        orchestrator.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 30_000)
        assertEquals("1", shell.props["persist.sys.retroid.gamepad_takeover"])

        orchestrator.reconcile(sessionActive = false, settings = extrasOn(), nowMs = 61_000)
        assertEquals("0", shell.props["persist.sys.retroid.gamepad_takeover"])
    }

    @Test
    fun theKeeperRunsExactlyWhileAnExtraIsApplied() {
        val files = InputMirrorFiles(temp.newFolder("app")) { ByteArrayInputStream(byteArrayOf(1)) }
        val orchestrator = orchestrator("Retroid Pocket 6", ExtrasKeeper(files, shell, monoNow = { 0L }))

        orchestrator.start(DockSessionStart.Docked, extrasOn())
        assertEquals(1, shell.launches)

        files.keeperPidFile.writeText("42\n")
        orchestrator.end(DockSessionEnd.Undocked, extrasOn())
        assertTrue(shell.commands.any { it.contains("pidof rp6dd_keeper") && it.contains("kill -TERM") })
    }

    // An extra that the pack no longer has can still be applied at update time. Its saved file is all
    // a restore needs.
    @Test
    fun anUpdateWhileUndockedGivesARemovedExtrasTimeoutBack() {
        leftByTheRemovedScreenExtra()

        orchestrator("Retroid Pocket 6").reconcile(sessionActive = false, settings = extrasOn(), nowMs = 1_000)

        assertEquals("600000", shell.settings[SCREEN_TIMEOUT])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun anUpdateWhileDockedKeepsARemovedExtraUntilUndock() {
        leftByTheRemovedScreenExtra()
        val stillOn = extrasOn().copy(enabledSystemExtraIds = listOf("handheld_screen_dim"))
        val orchestrator = orchestrator("Retroid Pocket 6")

        orchestrator.start(DockSessionStart.Resumed, stillOn)
        orchestrator.reconcile(sessionActive = true, settings = stillOn, nowMs = 1_000)
        assertEquals("15000", shell.settings[SCREEN_TIMEOUT])
        assertTrue(shell.commands.none { it.startsWith("settings put") })

        orchestrator.end(DockSessionEnd.Undocked, stillOn)
        assertEquals("600000", shell.settings[SCREEN_TIMEOUT])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    private fun leftByTheRemovedScreenExtra() {
        val saved =
            temp.newFile("from-0.1.json").apply {
                writeText(
                    """{"version":1,"extras":{"handheld_screen_dim":[""" +
                        """{"kind":"settings","namespace":"system","key":"screen_off_timeout","value":"600000"}]}}""",
                )
            }
        shell.settings[SCREEN_TIMEOUT] = "15000"
        store = SystemExtrasRestoreStore(saved)
    }

    // As the supervisor does: the session first, and the extras at the end of the same tick.
    private fun DockPadHookOrchestrator.start(
        reason: DockSessionStart,
        settings: MirrorSettings,
    ) {
        onDockSessionStarted(reason, settings)
        reconcile(sessionActive = true, settings = settings, nowMs = 0)
    }

    private fun DockPadHookOrchestrator.end(
        reason: DockSessionEnd,
        settings: MirrorSettings,
    ) {
        onDockSessionEnded(reason, settings)
        reconcile(sessionActive = false, settings = settings, nowMs = 0)
    }

    private fun extrasOn() =
        MirrorSettings(
            systemExtrasEnabled = true,
            enabledSystemExtraIds = listOf("gamepad_takeover"),
        )

    private var appListings = 0

    private fun orchestrator(
        model: String,
        keeper: ExtrasKeeper? = null,
    ) = DockPadHookOrchestrator(
        shell = shell,
        extras = store,
        callbacks =
            object : DockPadHookOrchestrator.Callbacks {
                override fun postNotification(notice: HookAction) {
                    notices += notice.textKey.orEmpty()
                }

                override fun postProblem(problem: DockPadHookOrchestrator.PackProblem) {
                    notices += problem.toString()
                }

                override fun requestMirrorStop() {
                    stops++
                }
            },
        loader = shippedLoader(model),
        offered = {
            appListings++
            emptyList()
        },
        keeper = keeper,
    )

    private fun shippedLoader(model: String) =
        PackLoader(
            object : PackSource {
                override fun list(dir: String): List<String> =
                    File(checkNotNull(javaClass.classLoader.getResource(dir)).toURI()).list().orEmpty().toList()

                override fun open(path: String): InputStream =
                    checkNotNull(javaClass.classLoader.getResource(path)).openStream()
            },
            model,
        )

    private companion object {
        val SCREEN_TIMEOUT = SettingsPermit("system", "screen_off_timeout")
    }

    private class DeviceShell : MirrorShell {
        val props = mutableMapOf<String, String>()
        val settings = mutableMapOf<SettingsPermit, String>()

        override val isAvailable: Boolean = true
        var delivers = true
        var launches = 0
        val commands = mutableListOf<String>()

        override fun exec(command: String): Boolean {
            commands += command
            if (!delivers) return false
            Regex("""^setprop '([^']*)' '([^']*)'$""").find(command)?.let {
                val (key, value) = it.destructured
                if (value.isEmpty()) props.remove(key) else props[key] = value
            }
            Regex("""^settings put '([^']*)' '([^']*)' '([^']*)'$""").find(command)?.let {
                val (ns, key, value) = it.destructured
                settings[SettingsPermit(ns, key)] = value
            }
            return true
        }

        override fun read(command: String): String {
            Regex("""^v=\$\(settings get '([^']+)' '([^']+)'\) && echo "v=\${'$'}v"$""").find(command)?.let {
                return "v=" + (settings[SettingsPermit(it.groupValues[1], it.groupValues[2])] ?: "null")
            }
            Regex("""echo "v=\$\(getprop '([^']+)'\)"""").find(command)?.let {
                return "v=" + props[it.groupValues[1]].orEmpty()
            }
            return ""
        }

        override fun launchDaemon(
            command: String,
            binary: File,
        ): Boolean {
            launches++
            return true
        }
    }
}
