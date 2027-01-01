package com.odininputmirror.data

import android.content.Context
import android.content.SharedPreferences
import com.odininputmirror.data.BackupException.Reason
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.pack.ExtraNumber
import com.odininputmirror.domain.pack.ExtraOption
import com.odininputmirror.domain.pack.OptionRequirement
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsBackupTest {
    private val context = RuntimeEnvironment.getApplication()
    private val settings = AndroidMirrorSettingsRepository(context)
    private val profiles = AndroidProfileRepository(context)
    private val names = PadNames(prefs(PadNames.PREFS))
    private val layouts = PadLayouts(prefs(PadLayouts.PREFS))
    private val pad = MappingKey("uniq/aa")
    private val swap = Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)))

    private val extras =
        listOf(
            extra("performance", option("high")),
            extra(
                "fan",
                option("custom", ExtraNumber(10, 90, 50)),
                option("quiet", requires = OptionRequirement("performance", setOf("standard"))),
            ),
            extra("vibration"),
        )
    private val backup =
        SettingsBackup(
            settingsPrefs = prefs(PREFS),
            layoutPrefs = prefs(PadLayouts.PREFS),
            namePrefs = prefs(PadNames.PREFS),
            settings = settings,
            closable = { setOf("com.game.one", "com.game.two") },
            extras = { extras },
        )

    private fun prefs(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun option(
        id: String,
        number: ExtraNumber? = null,
        requires: OptionRequirement? = null,
    ) = ExtraOption(id, id, emptyList(), number, requires)

    private fun extra(
        id: String,
        vararg options: ExtraOption,
    ) = SystemExtraPack(id, id, "", emptyList(), emptyList(), options = options.toList())

    private fun fill() {
        settings.setHomeAsBackEnabled(true)
        settings.setDockController(DockController.BuiltIn)
        settings.setConnectDebounceMs(1_234)
        settings.setControllerSlotIds(listOf("uniq/aa", "", "uniq/bb", ""), listOf("Xbox", "", "Pro", ""))
        settings.setAutoCloseAppNames(listOf("com.game.one", "com.game.two"))
        settings.setHookPackageNames(listOf("com.game.one"))
        settings.setSystemExtrasEnabled(true)
        settings.setEnabledSystemExtraIds(listOf("vibration"))
        settings.setSystemExtraChoices(mapOf("performance" to "high", "fan" to "custom"))
        settings.setSystemExtraNumbers(mapOf("fan" to 40))
        settings.setSetupCompleted(true)
        profiles.saveRemaps(pad, swap)
        names.set("uniq/aa", "Blue Xbox")
        layouts.setSymmetric("uniq/bb", true)
    }

    /** As a fresh install has it, with setup done. */
    private fun wipe() {
        listOf(PREFS, PadNames.PREFS, PadLayouts.PREFS).forEach { prefs(it).edit().clear().commit() }
        settings.setSetupCompleted(true)
    }

    private fun everything() = listOf(PREFS, PadNames.PREFS, PadLayouts.PREFS).map { prefs(it).all.toMap() }

    private fun edited(change: JSONObject.() -> Unit) = JSONObject(backup.export()).apply(change).toString()

    private fun JSONObject.inSettings(
        key: String,
        value: Any,
    ) {
        getJSONObject("settings").put(key, value)
    }

    private fun refused(
        reason: Reason,
        text: String,
    ) {
        val before = everything()
        val error = assertThrows(BackupException::class.java) { backup.check(text) }
        assertEquals(reason, error.reason)
        assertEquals("a bad file changes nothing", before, everything())
    }

    private fun restored(text: String) = backup.restore(backup.check(text))

    @Test
    fun aBackupRestoredAfterAReinstallGivesEverythingBack() {
        fill()
        val before = settings.getSettings()
        val file = backup.export()
        wipe()

        restored(file)

        val after = settings.getSettings()
        assertEquals(before.copy(configGeneration = after.configGeneration), after)
        assertEquals(swap, profiles.remaps(pad))
        assertEquals(mapOf("uniq/aa" to "Blue Xbox"), names.all())
        assertTrue(layouts.isSymmetric("uniq/bb"))
    }

    @Test
    fun whatWasThereBeforeIsReplacedButTheSwitchAndSetupStay() {
        fill()
        val file = backup.export()
        settings.setMasterEnabled(false)
        settings.setVirtualMouseEnabled(true)
        names.set("uniq/zz", "Later Pad")
        profiles.saveRemaps(MappingKey("uniq/zz"), swap)
        val generation = settings.getSettings().configGeneration

        restored(file)

        val after = settings.getSettings()
        assertFalse(after.masterEnabled)
        assertTrue(after.setupCompleted)
        assertFalse(after.virtualMouse)
        assertEquals(generation + 1, after.configGeneration)
        assertEquals(setOf("uniq/aa"), names.all().keys)
        assertEquals(Remaps(), profiles.remaps(MappingKey("uniq/zz")))
    }

    @Test
    fun theFileLeavesOutTheSwitchAndWhatTheDaemonCounts() {
        fill()
        settings.setMasterEnabled(false)
        val saved = JSONObject(backup.export()).getJSONObject("settings")

        for (key in listOf(KEY_MASTER_ENABLED, KEY_SETUP_COMPLETED, KEY_CONFIG_GENERATION, KEY_SCHEMA_VERSION)) {
            assertFalse(key, saved.has(key))
        }
    }

    @Test
    fun aFileThatIsNotABackupIsRefused() {
        fill()
        refused(Reason.NotABackup, "")
        refused(Reason.NotABackup, "holiday photos")
        refused(Reason.NotABackup, "{}")
        refused(Reason.NotABackup, "{\"app\":\"another-app\"}")
        refused(Reason.NotABackup, "{\"app\":" + "[".repeat(200_000))
        refused(Reason.TooLarge, " ".repeat(SettingsBackup.MAX_CHARS + 1))
    }

    @Test
    fun aFileFromANewerVersionIsRefused() {
        refused(Reason.FromNewerVersion, edited { put("format", 2) })
        refused(Reason.FromNewerVersion, edited { put("schema", AndroidMirrorSettingsRepository.SCHEMA_VERSION + 1) })
    }

    @Test
    fun aDamagedFileIsRefusedWhole() {
        fill()
        refused(Reason.Damaged, edited { remove("schema") })
        refused(Reason.Damaged, edited { put("format", 0) })
        refused(Reason.Damaged, edited { remove("pad_names") })
        refused(Reason.Damaged, edited { inSettings(KEY_HOME_AS_BACK, "true") })
        refused(Reason.Damaged, edited { inSettings(KEY_CONNECT_DEBOUNCE_MS, 1.5) })
        refused(Reason.Damaged, edited { inSettings(KEY_DOCK_CONTROLLER, "Toaster") })
        refused(Reason.Damaged, edited { inSettings(KEY_MANUAL_INTERNAL_GUID, "two\nlines") })
        refused(Reason.Damaged, edited { inSettings(KEY_CONTROLLER_SLOT_IDS, "a\nb\nc\nd\ne") })
        refused(Reason.Damaged, edited { inSettings("${KEY_PROFILE_PREFIX}uniq/aa", "not a button map") })
        refused(Reason.Damaged, edited { inSettings("${KEY_PROFILE_PREFIX}uniq/aa", "v2\nremap") })
        refused(Reason.Damaged, edited { getJSONObject("pad_names").put("uniq/aa", 7) })
        refused(Reason.Damaged, edited { getJSONObject("pad_layouts").put("symmetric", "uniq/aa") })
        refused(Reason.Damaged, edited { getJSONObject("pad_layouts").put("symmetric", JSONArray(listOf(1))) })
    }

    @Test
    fun onlyAppsAutoCloseOffersAreTaken() {
        fill()
        restored(
            edited {
                inSettings(KEY_AUTO_CLOSE_APP_NAMES, "com.android.systemui\ncom.game.two\nx; reboot")
                inSettings(KEY_HOOK_PACKAGE_NAMES, "com.android.systemui\ncom.game.two")
            },
        )

        assertEquals(listOf("com.game.two"), settings.getSettings().autoCloseAppNames)
        assertEquals(listOf("com.game.two"), settings.getSettings().hookPackageNames)
    }

    @Test
    fun onlyExtrasThisDeviceHasAreTaken() {
        restored(
            edited {
                inSettings(KEY_ENABLED_SYSTEM_EXTRA_IDS, "vibration\nself_destruct")
                inSettings(KEY_SYSTEM_EXTRA_CHOICES, "performance=ludicrous\nfan=quiet\nlights=on")
                inSettings(KEY_SYSTEM_EXTRA_NUMBERS, "fan=900\nlights=1\nperformance=5")
            },
        )
        val after = settings.getSettings()
        assertEquals(listOf("vibration"), after.enabledSystemExtraIds)
        // The quiet fan needs a performance choice that is not there.
        assertEquals(emptyMap<String, String>(), after.systemExtraChoices)
        assertEquals(emptyMap<String, Int>(), after.systemExtraNumbers)
    }

    @Test
    fun onlyAppsAndExtrasThisDeviceLacksCountAsLeftOut() {
        fill()

        fun leftOut(change: JSONObject.() -> Unit) = backup.check(edited(change)).leftOut

        assertFalse(leftOut {})
        // On this device, and only held back by another choice.
        assertFalse(leftOut { inSettings(KEY_SYSTEM_EXTRA_CHOICES, "fan=quiet") })
        assertTrue(leftOut { inSettings(KEY_AUTO_CLOSE_APP_NAMES, "com.game.one\ncom.gone") })
        assertTrue(leftOut { inSettings(KEY_ENABLED_SYSTEM_EXTRA_IDS, "self_destruct") })
        assertTrue(leftOut { inSettings(KEY_SYSTEM_EXTRA_CHOICES, "performance=ludicrous") })
        assertTrue(leftOut { inSettings(KEY_SYSTEM_EXTRA_NUMBERS, "fan=900") })
    }

    @Test
    fun aControllerInTwoSlotsKeepsOnlyTheFirst() {
        restored(
            edited {
                inSettings(KEY_CONTROLLER_SLOT_IDS, "1:2/uniq/aa\nuniq/bb\nuniq/aa\n")
                inSettings(KEY_CONTROLLER_SLOT_NAMES, "Xbox\nPro\nXbox again\n")
            },
        )

        assertEquals(listOf("1:2/uniq/aa", "uniq/bb", "", ""), settings.getSettings().controllerSlotIds)
        assertEquals(listOf("Xbox", "Pro", "", ""), settings.getSettings().controllerSlotNames)
    }

    @Test
    fun aRestoreThatCannotBeWrittenPutsEverythingBack() {
        fill()
        val file = backup.export()
        settings.setHomeAsBackEnabled(false)
        names.set("uniq/aa", "Later name")
        val before = everything()
        val full =
            SettingsBackup(
                prefs(PREFS),
                prefs(PadLayouts.PREFS),
                FailsOnce(prefs(PadNames.PREFS)),
                settings,
                { setOf("com.game.one", "com.game.two") },
                { extras },
            )

        val error = assertThrows(BackupException::class.java) { full.restore(full.check(file)) }

        assertEquals(Reason.NotSaved, error.reason)
        assertEquals(before, everything())
        assertFalse(settings.getSettings().homeAsBack)
    }

    /** Its first save reaches memory and not the disk, as on a full one. */
    private class FailsOnce(
        private val prefs: SharedPreferences,
    ) : SharedPreferences by prefs {
        private var failed = false

        override fun edit(): SharedPreferences.Editor {
            val edit = prefs.edit()
            return object : SharedPreferences.Editor by edit {
                override fun clear() = apply { edit.clear() }

                override fun commit() = edit.commit() && failed.also { failed = true }
            }
        }
    }

    @Test
    fun aKeyThisVersionDoesNotKnowIsNotWritten() {
        restored(
            edited {
                inSettings("surprise", "x")
                inSettings(KEY_MASTER_ENABLED, false)
                getJSONObject("pad_layouts").put("surprise", "x")
            },
        )

        assertFalse(prefs(PREFS).contains("surprise"))
        assertFalse(prefs(PadLayouts.PREFS).contains("surprise"))
        assertTrue(settings.getSettings().masterEnabled)
    }

    @Test
    fun namesAreCleanedAsTypedOnesAre() {
        restored(edited { getJSONObject("pad_names").put("uniq/aa", "A\nB" + "x".repeat(99)).put("uniq/bb", "  ") })

        assertEquals(mapOf("uniq/aa" to PadNames.clean("A\nB" + "x".repeat(99))), names.all())
    }

    @Test
    fun anOlderFileGoesThroughTheMigrations() {
        restored(
            edited {
                put("schema", 2)
                inSettings(LEGACY_KEY_AUTO_MIRROR_ENABLED, false)
            },
        )

        assertEquals(DockController.BuiltIn, settings.getSettings().dockController)
        assertFalse(prefs(PREFS).contains(LEGACY_KEY_AUTO_MIRROR_ENABLED))
        assertEquals(
            AndroidMirrorSettingsRepository.SCHEMA_VERSION,
            prefs(PREFS).getInt(KEY_SCHEMA_VERSION, 0),
        )
    }

    @Test
    fun settingsFromANewerAppAreNeitherSavedNorReplaced() {
        val file = backup.export()
        prefs(PREFS).edit().putInt(KEY_SCHEMA_VERSION, 99).commit()
        val later =
            SettingsBackup(
                prefs(PREFS),
                prefs(PadLayouts.PREFS),
                prefs(PadNames.PREFS),
                AndroidMirrorSettingsRepository(context),
                { emptySet() },
                { extras },
            )

        assertEquals(
            Reason.FromNewerVersion,
            assertThrows(BackupException::class.java) { later.export() }.reason,
        )
        assertEquals(
            Reason.NotSaved,
            assertThrows(BackupException::class.java) { later.restore(later.check(file)) }.reason,
        )
        assertEquals(99, prefs(PREFS).getInt(KEY_SCHEMA_VERSION, 0))
    }
}
