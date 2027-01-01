package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The shipped Pocket 6 extras against a handheld that, as the real one does, sets the fan itself. */
class SyncExtrasTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val handheld = Handheld()
    private val charging = ChargingWatch { handheld.timeMs }
    private val pack = shippedRp6()
    private lateinit var store: SystemExtrasRestoreStore
    private lateinit var runner: HookRunner
    private lateinit var before: Map<String, String>
    private var nowMs = 0L

    @Before
    fun setUp() {
        HookEventLog.clear()
        store = store()
        runner = runner()
        before = handheld.values.toMap()
    }

    @Test
    fun everyExtraIsAppliedAndEverythingGoesBack() {
        sync(everything())

        assertEquals("2", handheld["performance_mode"])
        assertEquals("2", handheld["persist.vendor.debug.mode"])
        assertEquals("6", handheld["fan_mode"])
        assertEquals("70", handheld["fan_speed"])
        assertEquals("60.0", handheld["min_refresh_rate"])
        assertEquals("60.0", handheld["peak_refresh_rate"])
        assertEquals("1", handheld["is_charging_separation"])
        assertEquals("0,0", handheld["joystick_light_enabled"])
        assertEquals("0", handheld["vibrate_on"])
        assertEquals("1", handheld["zen_mode"])

        store.restoreAll(privileged())
        handheld.settle()

        assertEquals(before, handheld.values)
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun theUninstallPlanHoldsEachSettingOnceWithTheFanAfterPerformance() {
        sync(everything())

        val lines = File(temp.root, "plan").readLines().drop(1)
        val keys = lines.map { it.split('\t') }.map { if (it[0].startsWith("settings")) it[2] else it[1] }
        assertEquals(keys.distinct(), keys)
        assertTrue("dnd\toff" in lines)
        assertTrue(keys.indexOf("performance_mode") < keys.indexOf("fan_mode"))
        assertEquals("settings\tsystem\tfan_mode\t4", lines.single { "fan_mode" in it })
    }

    @Test
    fun nothingIsWrittenAgainWhileNothingChanges() {
        sync(everything())
        handheld.commands.clear()

        sync(everything())

        assertTrue(handheld.commands.isEmpty())
    }

    @Test
    fun aChangeMadeInRetroidsOwnSettingsWhileDockedStaysUntilUndock() {
        sync(choices("fan" to "sport"))
        handheld["fan_mode"] = "1"

        sync(choices("fan" to "sport"))
        assertEquals("1", handheld["fan_mode"])

        restoreAll()
        assertEquals("4", handheld["fan_mode"])
    }

    @Test
    fun switchingOptionsKeepsTheFirstOriginal() {
        sync(choices("fan" to "sport"))
        sync(choices("fan" to "quiet"))
        assertEquals("1", handheld["fan_mode"])

        sync(choices())

        assertEquals("4", handheld["fan_mode"])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun oneExtraGoesBackWhileTheOthersStay() {
        sync(everything())
        sync(everything().copy(enabledSystemExtraIds = everything().enabledSystemExtraIds - "stick_lights"))

        assertEquals("1,1", handheld["joystick_light_enabled"])
        assertEquals("1", handheld["is_charging_separation"])
        assertFalse("stick_lights" in store.trackedExtraIds())
    }

    @Test
    fun useExtrasOffPutsEverythingBackAndOnAppliesItAgain() {
        sync(everything())
        sync(everything().copy(systemExtrasEnabled = false))
        assertEquals(before, handheld.values)

        sync(everything())
        assertEquals("6", handheld["fan_mode"])
    }

    @Test
    fun performanceAloneLeavesTheFanAsTheHandheldHadIt() {
        handheld["fan_mode"] = "5"
        sync(choices("performance" to "high"))
        assertEquals("5", handheld["fan_mode"])

        sync(choices())
        assertEquals("5", handheld["fan_mode"])
        assertEquals("", handheld["performance_mode"])
    }

    @Test
    fun aFanThatWasOffStaysOnInAFasterMode() {
        handheld["fan_mode"] = "0"
        sync(choices("performance" to "high"))
        assertEquals("4", handheld["fan_mode"])

        restoreAll()
        assertEquals("0", handheld["fan_mode"])
    }

    @Test
    fun aFanThatWasOffRunsOnSmartOnceItsOwnChoiceGoesBackInAFasterMode() {
        handheld["fan_mode"] = "0"
        sync(choices("fan" to "sport", "performance" to "high"))
        sync(choices("performance" to "high"))
        assertEquals("4", handheld["fan_mode"])

        // Standard allows a fan that is off.
        sync(choices("performance" to "standard"))
        assertEquals("0", handheld["fan_mode"])
    }

    @Test
    fun theFanStaysOnWhenStandardPerformanceCouldNotBeSet() {
        sync(choices("performance" to "high", "fan" to "sport"))
        handheld.refuses = { "performance_mode" in it }
        sync(choices("performance" to "standard", "fan" to "off"))
        assertEquals("5", handheld["fan_mode"])

        handheld.refuses = { false }
        nowMs += 60_000
        sync(choices("performance" to "standard", "fan" to "off"))
        assertEquals("0", handheld["performance_mode"])
        assertEquals("0", handheld["fan_mode"])

        sync(choices())
        assertEquals("4", handheld["fan_mode"])
    }

    @Test
    fun aFanCorrectionThatFailsIsTriedAgainAfterAMinute() {
        sync(choices("fan" to "sport"))
        handheld.refuses = { "fan_mode" in it }
        sync(choices("fan" to "sport", "performance" to "high"))
        assertEquals("4", handheld["fan_mode"])
        handheld.refuses = { false }

        nowMs += 30_000
        sync(choices("fan" to "sport", "performance" to "high"))
        assertEquals("4", handheld["fan_mode"])

        nowMs += 30_000
        sync(choices("fan" to "sport", "performance" to "high"))
        assertEquals("5", handheld["fan_mode"])
    }

    @Test
    fun theFanIsSetAgainWhenOnlyPartOfAPerformanceChangeWorked() {
        sync(choices("fan" to "sport"))
        handheld.refuses = { "persist.vendor.debug.mode" in it }

        sync(choices("fan" to "sport", "performance" to "high"))

        assertEquals("5", handheld["fan_mode"])
    }

    @Test
    fun theFanGoesBackAtOnceAfterAPerformanceChangeThatFailed() {
        sync(choices("fan" to "sport", "performance" to "high"))
        handheld.refuses = { "performance_mode" in it }
        sync(choices("fan" to "sport", "performance" to "standard"))
        handheld.refuses = { false }

        sync(choices("performance" to "standard"))

        assertEquals("4", handheld["fan_mode"])
    }

    @Test
    fun aPoweredDockDoesNotHideTheHandheldsOwnFanMode() {
        handheld["fan_mode"] = "6"
        charging.begin(mapOf("fan_mode" to "4"), mapOf("fan_mode" to "6"), isCharging = false)
        startCharging()

        sync(choices("fan" to "sport", "performance" to "high"))
        assertEquals("5", handheld["fan_mode"])

        restoreAll()
        assertEquals("6", handheld["fan_mode"])
    }

    @Test
    fun theChosenFanModeComesBackWhenChargingStartsAgainWhileDocked() {
        charging.begin(mapOf("fan_mode" to "4"), mapOf("fan_mode" to "4"), isCharging = false)
        sync(choices("fan" to "sport"))
        charging.onValue("fan_mode", "5")
        startCharging()
        handheld.refuses = { "fan_mode" in it }

        sync(choices("fan" to "sport"))
        assertEquals("4", handheld["fan_mode"])

        handheld.refuses = { false }
        nowMs += 60_000
        sync(choices("fan" to "sport"))
        assertEquals("5", handheld["fan_mode"])
        handheld.commands.clear()
        sync(choices("fan" to "sport"))
        assertTrue(handheld.commands.isEmpty())
    }

    @Test
    fun chargingIsLeftAloneWithTheFanOnMatchHandheld() {
        charging.begin(mapOf("fan_mode" to "4"), mapOf("fan_mode" to "5"), isCharging = false)
        sync(switches("stick_lights"))
        startCharging()

        sync(switches("stick_lights"))

        assertEquals("4", handheld["fan_mode"])
    }

    private fun startCharging() {
        charging.onCharging(true)
        handheld["fan_mode"] = "4"
        charging.onValue("fan_mode", "4")
    }

    @Test
    fun theFanGoesBackAfterPerformanceWhenTheAppRestartedWhileDocked() {
        handheld["fan_mode"] = "5"
        sync(choices("performance" to "high"))
        store = store()
        runner = runner()

        restoreAll()

        assertEquals("5", handheld["fan_mode"])
    }

    @Test
    fun aTurnOffDuringTheExtrasStopsTheRest() {
        var turnedOff = false
        handheld.onCommand = { if ("is_charging_separation" in it) turnedOff = true }

        runner.syncExtras(pack, everything(), nowMs) { turnedOff }

        assertEquals("1", handheld["is_charging_separation"])
        assertEquals("1,1", handheld["joystick_light_enabled"])
        assertEquals("0", handheld["zen_mode"])
        assertFalse("stick_lights" in store.trackedExtraIds())
        restoreAll()
        assertEquals(before, handheld.values)
    }

    @Test
    fun theHandheldsOwnValueGoesBackAndNotThePacks() {
        handheld["accelerometer_rotation"] = "0"
        sync(switches("tv_landscape"))
        restoreAll()

        assertEquals("0", handheld["accelerometer_rotation"])
    }

    @Test
    fun theWaitForTheFirmwareIsSpentOnTheOtherExtras() {
        handheld.commandMs = 200
        sync(everything())
        val appliedPauses = handheld.paused
        handheld.paused = 0
        restoreAll()

        assertTrue("$appliedPauses", appliedPauses < 1_000)
        assertTrue("${handheld.paused}", handheld.paused < 1_000)
        assertEquals(before, handheld.values)
    }

    @Test
    fun theFanIsSetAgainWhenPerformanceChangesAfterIt() {
        sync(choices("fan" to "sport"))
        sync(choices("fan" to "sport", "performance" to "performance"))
        assertEquals("5", handheld["fan_mode"])

        sync(choices("fan" to "sport", "performance" to "standard"))
        assertEquals("5", handheld["fan_mode"])

        // And when performance goes back while the fan stays.
        sync(choices("fan" to "sport"))
        assertEquals("5", handheld["fan_mode"])

        sync(choices())
        assertEquals("4", handheld["fan_mode"])
    }

    @Test
    fun theFanGoesBackOnItsOwnWhilePerformanceStays() {
        sync(choices("fan" to "sport", "performance" to "high"))
        sync(choices("performance" to "high"))

        assertEquals("4", handheld["fan_mode"])
        assertEquals("2", handheld["performance_mode"])

        restoreAll()
        assertEquals("4", handheld["fan_mode"])
    }

    @Test
    fun doNotDisturbThatWasAlreadyOnIsLeftAlone() {
        handheld["zen_mode"] = "2"
        sync(switches("do_not_disturb"))
        sync(switches())
        restoreAll()

        assertEquals("2", handheld["zen_mode"])
        assertTrue(handheld.commands.none { "set_dnd" in it })
    }

    @Test
    fun doNotDisturbThatGoesOffAMomentLaterCountsAsPutBack() {
        sync(switches("do_not_disturb"))
        handheld.silenceEndsLate = true

        store.restoreAll(privileged())

        assertEquals("0", handheld["zen_mode"])
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun doNotDisturbSurvivesARestartAndGoesOff() {
        sync(switches("do_not_disturb"))
        store = store()
        runner = runner()
        sync(switches("do_not_disturb"))
        assertEquals("1", handheld["zen_mode"])

        restoreAll()
        assertEquals("0", handheld["zen_mode"])
    }

    @Test
    fun aRestartedProcessPutsBackWhatIsNoLongerWanted() {
        sync(everything())
        store = store()
        runner = runner()

        sync(choices("fan" to "sport"))

        assertEquals(setOf("fan"), store.trackedExtraIds())
        assertEquals("5", handheld["fan_mode"])
        assertEquals("1,1", handheld["joystick_light_enabled"])
    }

    @Test
    fun aWriteThatFailsIsTriedAgainAfterAMinute() {
        handheld.refuses = { "joystick" in it }
        sync(switches("stick_lights", "vibration"))
        assertEquals("0", handheld["vibrate_on"])
        handheld.refuses = { false }

        nowMs += 30_000
        sync(switches("stick_lights", "vibration"))
        assertEquals("1,1", handheld["joystick_light_enabled"])

        nowMs += 30_000
        sync(switches("stick_lights", "vibration"))
        assertEquals("0,0", handheld["joystick_light_enabled"])
    }

    @Test
    fun aRestoreThatFailsKeepsTheOriginalAndIsTriedAgainAfterAMinute() {
        sync(switches("stick_lights"))
        handheld.refuses = { true }
        sync(switches())
        handheld.refuses = { false }
        assertTrue("stick_lights" in store.trackedExtraIds())

        nowMs += 30_000
        sync(switches())
        assertEquals("0,0", handheld["joystick_light_enabled"])

        nowMs += 30_000
        sync(switches())
        assertEquals("1,1", handheld["joystick_light_enabled"])
    }

    @Test
    fun aNewChoiceDoesNotWaitOutAFailure() {
        handheld.refuses = { "fan_mode" in it }
        sync(choices("fan" to "sport"))
        handheld.refuses = { false }

        sync(choices("fan" to "quiet"))

        assertEquals("1", handheld["fan_mode"])
    }

    @Test
    fun whenNothingCanBeReadOnlyOneExtraIsTried() {
        handheld.readable = false
        sync(everything())

        assertEquals(1, HookEventLog.snapshot().count { "could not be read or saved" in it })
        assertTrue(handheld.commands.isEmpty())
    }

    private fun sync(settings: MirrorSettings) {
        runner.syncExtras(pack, settings, nowMs)
        handheld.settle()
    }

    private fun restoreAll() {
        store.restoreAll(privileged())
        handheld.settle()
    }

    private fun choices(vararg chosen: Pair<String, String>) =
        MirrorSettings(systemExtrasEnabled = true, systemExtraChoices = chosen.toMap())

    private fun switches(vararg ids: String) =
        MirrorSettings(systemExtrasEnabled = true, enabledSystemExtraIds = ids.toList())

    private fun everything() =
        MirrorSettings(
            systemExtrasEnabled = true,
            enabledSystemExtraIds = pack.systemExtras.filter { it.options.isEmpty() }.map { it.id },
            systemExtraChoices = mapOf("performance" to "high", "fan" to "customize", "refresh_rate" to "hz_60"),
            systemExtraNumbers = mapOf("fan" to 70),
        )

    private fun privileged() = PrivilegedHookShell(handheld)

    private fun store() =
        SystemExtrasRestoreStore(
            File(temp.root, "baselines.json"),
            File(temp.root, "plan"),
            pause = handheld::pause,
            clock = { handheld.timeMs },
            charging = charging,
        )

    private fun runner() =
        HookRunner(
            parseActionCatalog(shipped("packs/hooks/actions.json")),
            privileged(),
            store,
            object : HookRunner.Callbacks {
                override fun postNotification(notice: HookAction) = Unit

                override fun requestMirrorStop() = Unit
            },
        )

    private fun shippedRp6(): DevicePack = parseDevicePack(shipped("packs/devices/rp6.json"))

    private fun shipped(path: String) =
        JSONObject(checkNotNull(javaClass.classLoader.getResourceAsStream(path)).bufferedReader().use { it.readText() })

    /** Settings and properties share one map, by key; an unset one is left out. */
    private class Handheld : MirrorShell {
        val values =
            mutableMapOf(
                "persist.sys.retroid.gamepad_takeover" to "0",
                "accelerometer_rotation" to "1",
                "user_rotation" to "0",
                "fan_mode" to "4",
                "min_refresh_rate" to "120.00001",
                "peak_refresh_rate" to "120.00001",
                "is_charging_separation" to "0",
                "joystick_light_enabled" to "1,1",
                "zen_mode" to "0",
            )
        val commands = mutableListOf<String>()
        var refuses: (String) -> Boolean = { false }
        var readable = true

        // What the firmware will do about a performance change, a moment later.
        private var performanceChanged = false
        private var performanceChangedAtMs = 0L
        private var silenceEnding = false

        var onCommand: (String) -> Unit = {}
        var silenceEndsLate = false
        var commandMs = 0L
        var timeMs = 0L
        var paused = 0L

        fun pause(ms: Long) {
            paused += ms
            timeMs += ms
            settle()
        }

        operator fun get(key: String) = values[key].orEmpty()

        operator fun set(
            key: String,
            value: String,
        ) {
            values[key] = value
        }

        fun settle() {
            if (silenceEnding) values["zen_mode"] = "0"
            silenceEnding = false
            if (!performanceChanged) return
            performanceChanged = false
            val mode = values["performance_mode"] ?: "0"
            values["fan_mode"] = if (mode == "0") "1" else "4"
            values["persist.vendor.debug.mode"] = mode
        }

        override val isAvailable = true

        override fun exec(command: String): Boolean {
            commands += command
            timeMs += commandMs
            if (timeMs - performanceChangedAtMs >= FIRMWARE_ANSWER_MS) settle()
            onCommand(command)
            if (refuses(command)) return false
            val words = Regex("'([^']*)'").findAll(command).map { it.groupValues[1] }.toList()
            when {
                command == "cmd notification set_dnd priority" -> values["zen_mode"] = "1"
                command == "cmd notification set_dnd off" && silenceEndsLate -> silenceEnding = true
                command == "cmd notification set_dnd off" -> values["zen_mode"] = "0"
                command.startsWith("setprop") -> put(words[0], words[1].ifEmpty { null })
                command.startsWith("settings put") -> put(words[1], words[2])
                command.startsWith("settings delete") -> put(words[1], null)
                else -> error(command)
            }
            return true
        }

        private fun put(
            key: String,
            value: String?,
        ) {
            if (key == "performance_mode" && values[key] != value) {
                performanceChanged = true
                performanceChangedAtMs = timeMs
            }
            if (value == null) values.remove(key) else values[key] = value
        }

        override fun read(command: String): String {
            if (!readable) return ""
            val words = Regex("'([^']*)'").findAll(command).map { it.groupValues[1] }.toList()
            return "v=" + if ("getprop" in command) values[words[0]].orEmpty() else values[words[1]] ?: "null"
        }

        override fun launchDaemon(
            command: String,
            binary: File,
        ) = true
    }

    private companion object {
        const val FIRMWARE_ANSWER_MS = 300L
    }
}
