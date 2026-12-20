package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit
import com.odininputmirror.domain.pack.SystemExtraPack
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SystemExtrasRestoreStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val shell = ScriptedShell()
    private val privileged = PrivilegedHookShell(shell)
    private lateinit var baselineFile: File

    @Before
    fun setUp() {
        SystemExtrasRestoreStore.clearAll()
        baselineFile = temp.newFile("baselines.json")
        SystemExtrasRestoreStore.attach(baselineFile)
        shell.reset()
    }

    @Test
    fun captureThenRestorePutsPreviousSettingsValue() {
        val permit = SettingsPermit("system", "user_rotation")
        shell.settingsValues[permit] = "0"
        val device =
            device(
                settings = setOf(permit),
                extras =
                    listOf(
                        SystemExtraPack(
                            id = "tv_landscape",
                            label = "TV",
                            description = "",
                            dockActions =
                                listOf(
                                    HookAction("settings", namespace = "system", key = "user_rotation", value = "1"),
                                ),
                            undockActions = emptyList(),
                        ),
                    ),
            )
        val extra = device.systemExtras.first()
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, device)
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())

        SystemExtrasRestoreStore.restore(privileged, device, "tv_landscape")
        assertTrue(
            shell.execCommands.any {
                it.contains("settings put") &&
                    it.contains("user_rotation") &&
                    it.contains("0")
            },
        )
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreSkipsUnpermittedKeys() {
        val permit = SettingsPermit("system", "user_rotation")
        shell.settingsValues[permit] = "0"
        val device =
            device(
                settings = setOf(permit),
                extras =
                    listOf(
                        SystemExtraPack(
                            id = "tv_landscape",
                            label = "TV",
                            description = "",
                            dockActions =
                                listOf(
                                    HookAction("settings", namespace = "system", key = "user_rotation", value = "1"),
                                ),
                            undockActions = emptyList(),
                        ),
                    ),
            )
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        val lockedDown = device.copy(permittedSettings = emptySet())
        SystemExtrasRestoreStore.restore(privileged, lockedDown, "tv_landscape")
        assertFalse(shell.execCommands.any { it.contains("settings put") })
        // The write never happened, so the captured value has to stay for a later undock.
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())
    }

    @Test
    fun unsetSettingsAreRestoredByDelete() {
        val permit = SettingsPermit("system", "user_rotation")
        shell.settingsValues[permit] = "null"
        val device =
            device(
                settings = setOf(permit),
                extras =
                    listOf(
                        SystemExtraPack(
                            id = "tv_landscape",
                            label = "TV",
                            description = "",
                            dockActions =
                                listOf(
                                    HookAction("settings", namespace = "system", key = "user_rotation", value = "1"),
                                ),
                            undockActions = emptyList(),
                        ),
                    ),
            )
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())

        SystemExtrasRestoreStore.restore(privileged, device, "tv_landscape")
        assertTrue(
            shell.execCommands.any { it.contains("settings delete") && it.contains("user_rotation") },
        )
        assertFalse(shell.execCommands.any { it.contains("settings put") })
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun failedSettingsReadStillUndoesTheDockWrite() {
        val permit = SettingsPermit("system", "user_rotation")
        val device =
            device(
                settings = setOf(permit),
                extras =
                    listOf(
                        SystemExtraPack(
                            id = "tv_landscape",
                            label = "TV",
                            description = "",
                            dockActions =
                                listOf(
                                    HookAction("settings", namespace = "system", key = "user_rotation", value = "1"),
                                ),
                            undockActions = emptyList(),
                        ),
                    ),
            )
        shell.readFails = true
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())
        shell.readFails = false
        SystemExtrasRestoreStore.restore(privileged, device, "tv_landscape")
        assertTrue(shell.execCommands.any { it.contains("settings delete") && it.contains("user_rotation") })
    }

    @Test
    fun unsetSettingUsesPackUndockValueWhenThePackHasOne() {
        val permit = SettingsPermit("system", "accelerometer_rotation")
        shell.settingsValues[permit] = "null"
        val device =
            device(
                settings = setOf(permit),
                extras =
                    listOf(
                        SystemExtraPack(
                            id = "tv_landscape",
                            label = "TV",
                            description = "",
                            dockActions =
                                listOf(
                                    HookAction(
                                        "settings",
                                        namespace = "system",
                                        key = "accelerometer_rotation",
                                        value = "0",
                                    ),
                                ),
                            undockActions =
                                listOf(
                                    HookAction(
                                        "settings",
                                        namespace = "system",
                                        key = "accelerometer_rotation",
                                        value = "1",
                                    ),
                                ),
                        ),
                    ),
            )
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        SystemExtrasRestoreStore.restore(privileged, device, "tv_landscape")
        assertTrue(
            shell.execCommands.any {
                it.contains("settings put") && it.contains("accelerometer_rotation") && it.contains("'1'")
            },
        )
    }

    @Test
    fun shippedRp6GamepadTakeoverRestoresCapturedBaseline() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())

        // Dock would have written "1"; undock must put the captured "0" back.
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(
            shell.execCommands.any {
                it.contains("setprop") &&
                    it.contains("persist.sys.retroid.gamepad_takeover") &&
                    it.contains("0")
            },
        )
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun shippedRp6TvLandscapeRestoresViaRestoreAll() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "tv_landscape" }
        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "1"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())

        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "0"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "1"
        SystemExtrasRestoreStore.restoreAll(privileged, pack)
        assertTrue(
            shell.execCommands.any {
                it.contains("settings put") && it.contains("accelerometer_rotation") && it.contains("1")
            },
        )
        assertTrue(
            shell.execCommands.any {
                it.contains("settings put") && it.contains("user_rotation") && it.contains("0")
            },
        )
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun unsetGamepadTakeoverIsRestoredAsUnset() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())

        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(shell.execCommands.contains("setprop 'persist.sys.retroid.gamepad_takeover' ''"))
        assertFalse("persist.sys.retroid.gamepad_takeover" in shell.props)
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun failedPropReadRestoresThePackOffValue() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.readFails = true
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())

        shell.readFails = false
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(shell.execCommands.contains("setprop 'persist.sys.retroid.gamepad_takeover' '0'"))
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreThatDoesNotReadBackKeepsTheBaseline() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"

        shell.writesApply = false
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())

        shell.writesApply = true
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreWithUnreadableResultKeepsTheBaseline() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)

        shell.readFails = true
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
    }

    @Test
    fun unsavableBaselineBlocksTheDockWrite() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        val missingDir = File(temp.root, "gone/baselines.json")
        SystemExtrasRestoreStore.attach(missingDir)

        assertFalse(SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack))
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun corruptBaselinesFileIsKeptAndReported() {
        baselineFile.writeText("{\"extras\": {\"gamepad_takeover\": [{\"kind\": \"setprop\"")
        SystemExtrasRestoreStore.attach(baselineFile)

        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
        val problem = SystemExtrasRestoreStore.loadProblem()
        assertTrue(problem != null && problem.contains("corrupt-"))
        val kept =
            temp.root
                .listFiles()
                .orEmpty()
                .single { it.name.startsWith("baselines.json.corrupt-") }
        assertTrue(kept.readText().contains("gamepad_takeover"))
    }

    @Test
    fun savedBaselinesCarryAVersion() {
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(
            privileged,
            pack.systemExtras.first { it.id == "gamepad_takeover" },
            pack,
        )

        assertEquals(1, JSONObject(baselineFile.readText()).getInt("version"))
    }

    @Test
    fun aFileFromBeforeTheVersionIsReadAndStampedOnce() {
        baselineFile.writeText(
            "{\"extras\": {\"gamepad_takeover\": [{\"kind\": \"setprop\", " +
                "\"key\": \"persist.sys.retroid.gamepad_takeover\", \"value\": \"0\"}]}}",
        )
        SystemExtrasRestoreStore.attach(baselineFile)

        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
        assertNull(SystemExtrasRestoreStore.loadProblem())
        val stamped = JSONObject(baselineFile.readText())
        assertEquals(1, stamped.getInt("version"))
        assertTrue(stamped.getJSONObject("extras").has("gamepad_takeover"))
    }

    @Test
    fun aFileFromANewerVersionIsKeptButNeverActedOn() {
        val future =
            "{\"version\": 2, \"extras\": {\"gamepad_takeover\": [{\"kind\": \"setprop\", " +
                "\"key\": \"persist.sys.retroid.gamepad_takeover\", \"value\": \"0\"}]}}"
        baselineFile.writeText(future)
        SystemExtrasRestoreStore.attach(baselineFile)
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"

        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
        assertTrue(SystemExtrasRestoreStore.loadProblem().orEmpty().contains("newer version"))
        assertFalse(
            SystemExtrasRestoreStore.captureUndockBaseline(
                privileged,
                pack.systemExtras.first { it.id == "gamepad_takeover" },
                pack,
            ),
        )
        SystemExtrasRestoreStore.restoreAll(privileged, pack)
        SystemExtrasRestoreStore.clearAll()
        assertTrue(shell.execCommands.none { it.contains("setprop") })
        assertEquals(future, baselineFile.readText())
    }

    @Test
    fun unknownBaselineKindIsTreatedAsCorrupt() {
        baselineFile.writeText("{\"extras\": {\"x\": [{\"kind\": \"future\", \"key\": \"k\"}]}}")
        SystemExtrasRestoreStore.attach(baselineFile)
        assertTrue(SystemExtrasRestoreStore.loadProblem() != null)
    }

    @Test
    fun failedRestoreKeepsTheBaselineUntilTheWriteSucceeds() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)

        shell.execSucceeds = false
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
        assertTrue(baselineFile.readText().contains("gamepad_takeover"))

        SystemExtrasRestoreStore.attach(baselineFile)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())

        shell.execSucceeds = true
        shell.execCommands.clear()
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(
            shell.execCommands.any {
                it.contains("setprop") && it.contains("persist.sys.retroid.gamepad_takeover") && it.contains("'0'")
            },
        )
        assertTrue(SystemExtrasRestoreStore.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreAllKeepsBaselinesWhenEveryWriteFails() {
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "1"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(
            privileged,
            pack.systemExtras.first { it.id == "gamepad_takeover" },
            pack,
        )
        SystemExtrasRestoreStore.captureUndockBaseline(
            privileged,
            pack.systemExtras.first { it.id == "tv_landscape" },
            pack,
        )

        shell.execSucceeds = false
        SystemExtrasRestoreStore.restoreAll(privileged, pack)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())

        SystemExtrasRestoreStore.attach(baselineFile)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
        assertTrue("tv_landscape" in SystemExtrasRestoreStore.trackedExtraIds())
    }

    @Test
    fun baselinesSurviveReloadFromDisk() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        SystemExtrasRestoreStore.captureUndockBaseline(privileged, extra, pack)

        // Re-attach the same file as a fresh process would: undock after a kill must still restore.
        SystemExtrasRestoreStore.attach(baselineFile)
        assertTrue("gamepad_takeover" in SystemExtrasRestoreStore.trackedExtraIds())
        SystemExtrasRestoreStore.restore(privileged, pack, "gamepad_takeover")
        assertTrue(
            shell.execCommands.any {
                it.contains("setprop") && it.contains("persist.sys.retroid.gamepad_takeover") && it.contains("0")
            },
        )
    }

    private fun shippedRp6(): DevicePack {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream("packs/devices/rp6.json"))
        return parseDevicePack(JSONObject(stream.bufferedReader().use { it.readText() }))
    }

    private fun device(
        settings: Set<SettingsPermit>,
        extras: List<SystemExtraPack>,
    ) = DevicePack(
        id = "test",
        displayName = "test",
        models = setOf("Test"),
        permittedSetprops = emptySet(),
        permittedSettings = settings,
        systemExtras = extras,
        dockHooks = emptyList(),
        undockHooks = emptyList(),
    )
}

/**
 * Behaves like the device: a delivered write changes what later reads return, an unset setting
 * reads as "null" and an unset property as "", and a failed privileged read returns "".
 */
private class ScriptedShell : MirrorShell {
    val execCommands = mutableListOf<String>()
    val settingsValues = mutableMapOf<SettingsPermit, String>()
    val props = mutableMapOf<String, String>()

    fun reset() {
        execCommands.clear()
        settingsValues.clear()
        props.clear()
        execSucceeds = true
        writesApply = true
        readFails = false
    }

    override val isAvailable: Boolean = true
    var execSucceeds = true

    /** False models a write PServer accepted that had no effect. */
    var writesApply = true
    var readFails = false

    override fun exec(command: String): Boolean {
        execCommands += command
        if (!execSucceeds) return false
        if (writesApply) apply(command)
        return true
    }

    private fun apply(command: String) {
        Regex("""^setprop '([^']*)' '([^']*)'$""").find(command)?.let {
            val (key, value) = it.destructured
            if (value.isEmpty()) props.remove(key) else props[key] = value
            return
        }
        Regex("""^settings put '([^']*)' '([^']*)' '([^']*)'$""").find(command)?.let {
            val (ns, key, value) = it.destructured
            settingsValues[SettingsPermit(ns, key)] = value
            return
        }
        Regex("""^settings delete '([^']*)' '([^']*)'$""").find(command)?.let {
            val (ns, key) = it.destructured
            settingsValues.remove(SettingsPermit(ns, key))
        }
    }

    override fun read(command: String): String {
        if (readFails) return ""
        val settingsMatch = Regex("""settings get '([^']+)' '([^']+)'""").find(command)
        if (settingsMatch != null) {
            val permit = SettingsPermit(settingsMatch.groupValues[1], settingsMatch.groupValues[2])
            return settingsValues[permit] ?: "null"
        }
        val propMatch = Regex("""echo "v=\$\(getprop '([^']+)'\)"""").find(command)
        if (propMatch != null) {
            return "v=" + props[propMatch.groupValues[1]].orEmpty()
        }
        return ""
    }

    override fun launchDaemon(command: String): Boolean = true
}
