package com.odininputmirror.data.pack

import com.odininputmirror.data.MirrorShell
import com.odininputmirror.data.fixtures.answerEach
import com.odininputmirror.data.fixtures.eachCommand
import com.odininputmirror.domain.model.BaselineProblem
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
    private lateinit var store: SystemExtrasRestoreStore

    @Before
    fun setUp() {
        baselineFile = temp.newFile("baselines.json")
        store = SystemExtrasRestoreStore(baselineFile)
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
        store.captureUndockBaseline(privileged, extra, device)
        assertTrue("tv_landscape" in store.trackedExtraIds())

        store.restoreAll(privileged)
        assertTrue(
            shell.execCommands.any {
                it.contains("settings put") &&
                    it.contains("user_rotation") &&
                    it.contains("0")
            },
        )
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun theUninstallRestorePlanFollowsTheBaselines() {
        val planFile = File(temp.root, "input_mirror.restore")
        store = SystemExtrasRestoreStore(baselineFile, restorePlanFile = planFile)
        // Nothing saved yet: a keeper left from before Clear storage must not be handed an empty plan.
        assertFalse(planFile.exists())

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
        assertTrue(store.captureUndockBaseline(privileged, device.systemExtras.first(), device))
        assertEquals("rp6dd-restore 1\nsettings\tsystem\tuser_rotation\t0\n", planFile.readText())

        store.restoreAll(privileged)
        // Emptied, never deleted: a missing plan is how the keeper knows the app is gone.
        assertEquals("rp6dd-restore 1\n", planFile.readText())
    }

    @Test
    fun aBaselineIsRestoredAfterAnUpdateDropsItsPermit() {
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
        store.captureUndockBaseline(privileged, device.systemExtras.first(), device)

        // A new store, as after the update restarts the app: the permit saved with the value is used.
        SystemExtrasRestoreStore(baselineFile).let { reloaded ->
            reloaded.restoreAll(privileged)
            assertTrue(shell.execCommands.any { it.contains("settings put") && it.contains("user_rotation") })
            assertTrue(reloaded.trackedExtraIds().isEmpty())
        }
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
        store.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        assertTrue("tv_landscape" in store.trackedExtraIds())

        store.restoreAll(privileged)
        assertTrue(
            shell.execCommands.any { it.contains("settings delete") && it.contains("user_rotation") },
        )
        assertFalse(shell.execCommands.any { it.contains("settings put") })
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun aSettingThatCannotBeReadStopsTheDockWrite() {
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
        assertFalse(store.captureUndockBaseline(privileged, device.systemExtras.first(), device))
        assertTrue(store.trackedExtraIds().isEmpty())

        shell.readFails = false
        assertTrue(store.captureUndockBaseline(privileged, device.systemExtras.first(), device))
        assertTrue("tv_landscape" in store.trackedExtraIds())
    }

    @Test
    fun aReadThatFailsOnceIsTriedAgain() {
        val pack = shippedRp6()
        shell.failNextReads = 1
        assertTrue(
            store.captureUndockBaseline(privileged, pack.systemExtras.first { it.id == "gamepad_takeover" }, pack),
        )

        val (rotation, device) = rotationExtra()
        shell.failNextReads = 1
        assertTrue(store.captureUndockBaseline(privileged, rotation, device))
    }

    @Test
    fun aSettingStoredEmptyIsNotAFailedRead() {
        val (rotation, device) = rotationExtra()
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = ""

        assertTrue(store.captureUndockBaseline(privileged, rotation, device))
    }

    private fun rotationExtra(): Pair<SystemExtraPack, DevicePack> {
        val action = HookAction("settings", namespace = "system", key = "user_rotation", value = "1")
        val extra = SystemExtraPack("tv_landscape", "TV", "", listOf(action), emptyList())
        return extra to device(setOf(SettingsPermit("system", "user_rotation")), extras = listOf(extra))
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
        store.captureUndockBaseline(privileged, device.systemExtras.first(), device)
        store.restoreAll(privileged)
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
        store.captureUndockBaseline(privileged, extra, pack)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())

        // Dock would have written "1"; undock must put the captured "0" back.
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"
        store.restoreAll(privileged)
        assertTrue(
            shell.execCommands.any {
                it.contains("setprop") &&
                    it.contains("persist.sys.retroid.gamepad_takeover") &&
                    it.contains("0")
            },
        )
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun shippedRp6TvLandscapeRestoresViaRestoreAll() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "tv_landscape" }
        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "1"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "0"
        store.captureUndockBaseline(privileged, extra, pack)
        assertTrue("tv_landscape" in store.trackedExtraIds())

        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "0"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "1"
        store.restoreAll(privileged)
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
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun unsetGamepadTakeoverIsRestoredAsUnset() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        store.captureUndockBaseline(privileged, extra, pack)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())

        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"
        store.restoreAll(privileged)
        assertTrue(shell.execCommands.contains("setprop 'persist.sys.retroid.gamepad_takeover' ''"))
        assertFalse("persist.sys.retroid.gamepad_takeover" in shell.props)
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun aPropThatCannotBeReadStopsTheDockWrite() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.readFails = true
        assertFalse(store.captureUndockBaseline(privileged, extra, pack))
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreThatDoesNotReadBackKeepsTheBaseline() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, extra, pack)
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"

        shell.writesApply = false
        store.restoreAll(privileged)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())

        shell.writesApply = true
        store.restoreAll(privileged)
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreWithUnreadableResultKeepsTheBaseline() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, extra, pack)

        shell.readFails = true
        store.restoreAll(privileged)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())
    }

    @Test
    fun oneUnreadableValueHoldsBackOnlyItsOwnExtra() {
        val pack = shippedRp6()
        shell.unreadable += "user_rotation"

        val ready = store.captureUndockBaselines(privileged, pack.systemExtras, pack)

        assertEquals(setOf("gamepad_takeover", "fan_performance"), ready)
        assertEquals(ready, store.trackedExtraIds())
    }

    @Test
    fun anExtraAlreadyAppliedKeepsItsFirstBaseline() {
        val pack = shippedRp6()
        val takeover = "persist.sys.retroid.gamepad_takeover"
        shell.props[takeover] = "0"
        store.captureUndockBaselines(privileged, pack.systemExtras.filter { it.id == "gamepad_takeover" }, pack)
        shell.props[takeover] = "1"

        assertEquals(3, store.captureUndockBaselines(privileged, pack.systemExtras, pack).size)
        store.restoreAll(privileged)

        assertEquals("0", shell.props[takeover])
    }

    @Test
    fun oneValueThatDoesNotReadBackKeepsOnlyItsOwnBaseline() {
        val pack = shippedRp6()
        store.captureUndockBaselines(privileged, pack.systemExtras, pack)

        shell.unreadable += "user_rotation"
        store.restoreAll(privileged)

        assertEquals(setOf("tv_landscape"), store.trackedExtraIds())
    }

    @Test
    fun everyExtraIsPutBackWithOneWriteAndOneRead() {
        val pack = shippedRp6()
        store.captureUndockBaselines(privileged, pack.systemExtras, pack)
        assertEquals(1, shell.readCount)

        store.restoreAll(privileged)

        assertEquals(1, shell.execCommands.size)
        assertEquals(2, shell.readCount)
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    // A rename is only safe from a power cut once its folder is flushed too.
    @Test
    fun theFolderIsFlushedAfterEachSave() {
        val permit = SettingsPermit("system", "user_rotation")
        shell.settingsValues[permit] = "3"
        val planFile = File(temp.root, "input_mirror.restore")
        val flushed = mutableListOf<String>()
        store =
            SystemExtrasRestoreStore(baselineFile, planFile) { folder ->
                assertEquals(temp.root, folder)
                flushed +=
                    folder
                        .list()
                        .orEmpty()
                        .filter { File(folder, it).length() > 0 }
                        .sorted()
                        .joinToString()
            }
        val pack = shippedRp6()

        assertTrue(store.captureUndockBaseline(privileged, pack.systemExtras.first { it.id == "tv_landscape" }, pack))

        assertEquals(listOf("baselines.json", "baselines.json, input_mirror.restore"), flushed)
    }

    @Test
    fun aFolderThatCannotBeFlushedStillLetsTheDockApply() {
        store = SystemExtrasRestoreStore(baselineFile) { throw java.io.IOException("no") }
        val pack = shippedRp6()

        assertTrue(store.captureUndockBaseline(privileged, pack.systemExtras.first { it.id == "tv_landscape" }, pack))
        assertTrue("tv_landscape" in store.trackedExtraIds())
    }

    @Test
    fun unsavableBaselineBlocksTheDockWrite() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        val missingDir = File(temp.root, "gone/baselines.json")
        store = SystemExtrasRestoreStore(missingDir)

        assertFalse(store.captureUndockBaseline(privileged, extra, pack))
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun corruptBaselinesFileIsKeptAndReported() {
        baselineFile.writeText("{\"extras\": {\"gamepad_takeover\": [{\"kind\": \"setprop\"")
        store = SystemExtrasRestoreStore(baselineFile)

        assertTrue(store.trackedExtraIds().isEmpty())
        val problem = store.loadProblem()
        val keptAs = (problem as BaselineProblem.Unreadable).keptAs
        assertTrue(keptAs.orEmpty().contains("corrupt-"))
        val kept =
            temp.root
                .listFiles()
                .orEmpty()
                .single { it.name.startsWith("baselines.json.corrupt-") }
        assertTrue(kept.readText().contains("gamepad_takeover"))
    }

    @Test
    fun aCorruptBaselinesFileLeavesTheRestorePlanAndKeepsACopy() {
        val plan = File(temp.root, "input_mirror.restore").apply { writeText("the old values\n") }
        baselineFile.writeText("not json")

        store = SystemExtrasRestoreStore(baselineFile, plan)

        assertEquals("the old values\n", plan.readText())
        val kept =
            temp.root
                .listFiles()
                .orEmpty()
                .single { it.name.startsWith("input_mirror.restore.kept-") }
        assertEquals("the old values\n", kept.readText())
    }

    @Test
    fun aRestoreThatCannotBeSavedIsNotReplayedAfterARestart() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        val plan = File(temp.root, "input_mirror.restore")
        store = SystemExtrasRestoreStore(baselineFile, plan)
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, extra, pack)
        assertTrue(plan.readText().contains("gamepad_takeover"))
        // A directory where the temporary file goes makes every later save fail.
        assertTrue(File(baselineFile.absolutePath + ".tmp").mkdir())

        store.restoreAll(privileged)

        assertFalse(plan.readText().contains("gamepad_takeover"))
        assertTrue(SystemExtrasRestoreStore(baselineFile).trackedExtraIds().isEmpty())
    }

    @Test
    fun aRestoreThatCouldNotBeSavedIsSavedLater() {
        val pack = shippedRp6()
        val props = pack.systemExtras.first { it.id == "gamepad_takeover" }
        val other = pack.systemExtras.first { it.id != "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, props, pack)
        store.captureUndockBaseline(privileged, other, pack)
        // Only the first extra goes back, so the file still has something to hold.
        shell.writesApply = false
        val blocker = File(baselineFile.absolutePath + ".tmp")
        assertTrue(blocker.mkdir())
        store.restoreAll(privileged)
        val restored = setOf(props.id, other.id) - store.trackedExtraIds()
        assertTrue(restored.isNotEmpty())
        assertTrue(store.trackedExtraIds().isNotEmpty())

        assertTrue(blocker.delete())
        store.retryUnsaved()

        assertEquals(store.trackedExtraIds(), SystemExtrasRestoreStore(baselineFile).trackedExtraIds())
    }

    @Test
    fun savedBaselinesCarryAVersion() {
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(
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
        store = SystemExtrasRestoreStore(baselineFile)

        assertTrue("gamepad_takeover" in store.trackedExtraIds())
        assertNull(store.loadProblem())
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
        store = SystemExtrasRestoreStore(baselineFile)
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "1"

        assertTrue(store.trackedExtraIds().isEmpty())
        assertTrue(store.loadProblem() is BaselineProblem.NewerVersion)
        assertFalse(
            store.captureUndockBaseline(
                privileged,
                pack.systemExtras.first { it.id == "gamepad_takeover" },
                pack,
            ),
        )
        store.restoreAll(privileged)
        assertTrue(shell.execCommands.none { it.contains("setprop") })
        assertEquals(future, baselineFile.readText())
    }

    @Test
    fun unknownBaselineKindIsTreatedAsCorrupt() {
        baselineFile.writeText("{\"extras\": {\"x\": [{\"kind\": \"future\", \"key\": \"k\"}]}}")
        store = SystemExtrasRestoreStore(baselineFile)
        assertTrue(store.loadProblem() != null)
    }

    @Test
    fun failedRestoreKeepsTheBaselineUntilTheWriteSucceeds() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, extra, pack)

        shell.execSucceeds = false
        store.restoreAll(privileged)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())
        assertTrue(baselineFile.readText().contains("gamepad_takeover"))

        store = SystemExtrasRestoreStore(baselineFile)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())

        shell.execSucceeds = true
        shell.execCommands.clear()
        store.restoreAll(privileged)
        assertTrue(
            shell.execCommands.any {
                it.contains("setprop") && it.contains("persist.sys.retroid.gamepad_takeover") && it.contains("'0'")
            },
        )
        assertTrue(store.trackedExtraIds().isEmpty())
    }

    @Test
    fun restoreAllKeepsBaselinesWhenEveryWriteFails() {
        val pack = shippedRp6()
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        shell.settingsValues[SettingsPermit("system", "accelerometer_rotation")] = "1"
        shell.settingsValues[SettingsPermit("system", "user_rotation")] = "0"
        store.captureUndockBaseline(
            privileged,
            pack.systemExtras.first { it.id == "gamepad_takeover" },
            pack,
        )
        store.captureUndockBaseline(
            privileged,
            pack.systemExtras.first { it.id == "tv_landscape" },
            pack,
        )

        shell.execSucceeds = false
        store.restoreAll(privileged)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())
        assertTrue("tv_landscape" in store.trackedExtraIds())

        store = SystemExtrasRestoreStore(baselineFile)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())
        assertTrue("tv_landscape" in store.trackedExtraIds())
    }

    @Test
    fun baselinesSurviveReloadFromDisk() {
        val pack = shippedRp6()
        val extra = pack.systemExtras.first { it.id == "gamepad_takeover" }
        shell.props["persist.sys.retroid.gamepad_takeover"] = "0"
        store.captureUndockBaseline(privileged, extra, pack)

        // Re-attach the same file as a fresh process would: undock after a kill must still restore.
        store = SystemExtrasRestoreStore(baselineFile)
        assertTrue("gamepad_takeover" in store.trackedExtraIds())
        store.restoreAll(privileged)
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
private fun SystemExtrasRestoreStore.captureUndockBaseline(
    shell: PrivilegedHookShell,
    extra: SystemExtraPack,
    device: DevicePack,
): Boolean = extra.id in captureUndockBaselines(shell, listOf(extra), device)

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

    /** Keys whose own read fails. */
    val unreadable = mutableSetOf<String>()

    /** This many reads fail, then they work again. */
    var failNextReads = 0

    override fun exec(command: String): Boolean {
        execCommands += command
        if (!execSucceeds) return false
        if (writesApply) eachCommand(command, ::apply)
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

    var readCount = 0

    override fun read(command: String): String {
        readCount++
        if (readFails) return ""
        if (failNextReads > 0) {
            failNextReads--
            return ""
        }
        return answerEach(command, ::answer)
    }

    private fun answer(command: String): String {
        if (unreadable.any { it in command }) return ""
        val settingsMatch = Regex("""^v=\$\(settings get '([^']+)' '([^']+)'\) && echo "v=\${'$'}v"$""").find(command)
        if (settingsMatch != null) {
            val permit = SettingsPermit(settingsMatch.groupValues[1], settingsMatch.groupValues[2])
            return "v=" + (settingsValues[permit] ?: "null")
        }
        val propMatch = Regex("""echo "v=\$\(getprop '([^']+)'\)"""").find(command)
        if (propMatch != null) {
            return "v=" + props[propMatch.groupValues[1]].orEmpty()
        }
        return ""
    }

    override fun launchDaemon(
        command: String,
        binary: File,
    ): Boolean = true
}
