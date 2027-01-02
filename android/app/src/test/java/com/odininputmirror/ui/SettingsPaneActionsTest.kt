package com.odininputmirror.ui

import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.AndroidMirrorSettingsRepository
import com.odininputmirror.data.DOWNLOAD_FOLDER
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.domain.usecase.UndoSystemChanges
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch

/** The Settings tab's buttons and dialogs, Reset and a Turn Off that did not finish included. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class SettingsPaneActionsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val settings by lazy { AndroidMirrorSettingsRepository(compose.activity) }
    private var resets = 0
    private var resetResult: PrivilegedResult<Unit> = PrivilegedResult.Ok(Unit)
    private var clears = 0
    private var restores = 0

    // Open unless a test holds one to see the work under way.
    private var restoring = CountDownLatch(0)
    private var clearing = CountDownLatch(0)
    private val graph by lazy { compose.activity.appGraph }
    private var turnOffReport = UndoSystemChanges.Report(emptyList())
    private var appOn = true
    private var shown by mutableStateOf(true)
    private lateinit var viewModel: SettingsViewModel
    private val files = linkedMapOf<String, String>()
    private var listing: () -> List<String> = { files.keys.toList() }

    private fun text(
        id: Int,
        vararg args: Any,
    ) = compose.activity.getString(id, *args)

    private fun show() {
        viewModel =
            SettingsViewModel(
                appContext = compose.activity,
                deps =
                    SettingsDependencies(
                        settingsRepository = settings,
                        buildReport = { "report" },
                        clearLogs = {
                            clearing.await()
                            clears++
                        },
                        wakeSupervisor = {},
                        resetProduct = {
                            resets++
                            resetResult
                        },
                        turnOff = { turnOffReport },
                        backup =
                            BackupActions(
                                export = graph.backup::export,
                                check = graph.backup::check,
                                restore = {
                                    restoring.await()
                                    restores++
                                },
                                list = { listing() },
                                read = { files.getValue(it) },
                            ),
                        loadInstalledApps = { emptyList() },
                        loadDockPad = {
                            DockPadSettingsUiState(
                                masterEnabled = appOn,
                                bluetoothReconnect = settings.getSettings().bluetoothReconnect,
                                enabledSystemExtraIds = settings.getSettings().enabledSystemExtraIds.toSet(),
                                systemExtras =
                                    listOf(
                                        SystemExtraPack(
                                            "example",
                                            "Example extra",
                                            "Does an example thing.",
                                            emptyList(),
                                            emptyList(),
                                            advanced = true,
                                        ),
                                    ),
                            )
                        },
                        diagnosticsCacheDir = compose.activity.cacheDir.resolve("diagnostics"),
                    ),
            )
        compose.setContent {
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                if (shown) SettingsPane(MirrorUiState(), viewModel, onSelectBuiltIn = {})
                SettingsFeedback(viewModel, SnackbarHostState())
            }
        }
    }

    // Actions finish on a background thread and post back to the main looper, which has to be run.
    private fun await(done: () -> Boolean) =
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            done()
        }

    private fun button(label: Int): SemanticsNodeInteraction =
        compose.onAllNodesWithText(text(label)).onFirst().performScrollTo()

    private fun inDialog(label: Int) =
        compose.onNode(hasText(text(label)) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun dialogShows(body: String) =
        compose.onAllNodes(hasText(body, substring = true) and hasAnyAncestor(isDialog())).fetchSemanticsNodes()

    private fun reconnectRow() = compose.onNodeWithTag(TestIds.BLUETOOTH_RECONNECT).performScrollTo()

    private fun openBackup(content: String) {
        files["backup.json"] = content
        viewModel.backup.open("backup.json")
    }

    @Test
    fun aGoodBackupIsRestoredOnlyOnceConfirmed() {
        show()
        openBackup(graph.backup.export())
        await { viewModel.state.value.backupToRestore != null }
        inDialog(R.string.settings_cancel).performClick()
        await { viewModel.state.value.backupToRestore == null }
        assertEquals(0, restores)

        openBackup(graph.backup.export())
        await { viewModel.state.value.backupToRestore != null }
        inDialog(R.string.settings_restore).performClick()
        await { restores == 1 && !viewModel.state.value.working }
        assertTrue(compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
    }

    private fun spins(tag: String) =
        compose
            .onAllNodes(
                hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate) and hasAnyAncestor(hasTestTag(tag)),
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            .isNotEmpty()

    @Test
    fun restoreSpinsWhileItRestoresAndNeitherRowSpinsForOtherWork() {
        show()
        restoring = CountDownLatch(1)
        openBackup(graph.backup.export())
        await { viewModel.state.value.backupToRestore != null }
        inDialog(R.string.settings_restore).performClick()
        await { spins(TestIds.RESTORE_BACKUP) }
        assertFalse(spins(TestIds.SAVE_BACKUP))
        restoring.countDown()
        await { !viewModel.state.value.working && !spins(TestIds.RESTORE_BACKUP) }

        clearing = CountDownLatch(1)
        compose.runOnUiThread { viewModel.clearLogs() }
        await { viewModel.state.value.working }
        assertFalse(spins(TestIds.RESTORE_BACKUP) || spins(TestIds.SAVE_BACKUP))
        clearing.countDown()
        await { clears == 1 && !viewModel.state.value.working }
    }

    @Test
    fun aFileThatIsNotABackupSaysSoAndAsksNothing() {
        show()
        val results = mutableListOf<String>()
        openBackup("holiday photos")
        await {
            viewModel.state.value.result
                ?.let(results::add)
            results.isNotEmpty()
        }

        assertTrue(results.first(), text(R.string.backup_not_a_backup) in results.first())
        assertNull(viewModel.state.value.backupToRestore)
        assertEquals(0, restores)
    }

    @Test
    fun checkForUpdatesOpensTheReleasesPage() {
        show()
        compose.onNodeWithTag(TestIds.CHECK_UPDATES).performScrollTo().performClick()

        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(RELEASES_URL, opened.dataString)
    }

    @Test
    fun withNoBrowserTheAddressIsShown() {
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        show()
        compose.onNodeWithTag(TestIds.CHECK_UPDATES).performScrollTo().performClick()

        await {
            RELEASES_URL in
                viewModel.state.value.result
                    .orEmpty()
        }
    }

    private fun chooseBackup() = compose.onNodeWithTag(TestIds.RESTORE_BACKUP).performScrollTo().performClick()

    @Test
    fun aBackupIsPickedFromTheListWithAController() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        show()
        files["rp6-dock-doctor-backup-20270102-090000.json"] = "newest"
        files["from my pc.json"] = graph.backup.export()
        chooseBackup()
        await { viewModel.state.value.backups != null }

        val newest = compose.onNodeWithTag(TestIds.part(TestIds.BACKUP, "rp6-dock-doctor-backup-20270102-090000.json"))
        newest.assertTextContains("Jan 2, 2027", substring = true)
        newest.assertIsFocused()
        // The list stops asking for focus once it has it.
        compose.mainClock.advanceTimeBy(1_000)
        newest.performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag(TestIds.part(TestIds.BACKUP, "from my pc.json")).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionCenter)
        }

        await { viewModel.state.value.backupToRestore != null }
        assertNull(viewModel.state.value.backups)
    }

    @Test
    fun aListReadAfterSettingsWasLeftIsNotShown() {
        val asked = CountDownLatch(1)
        listing = {
            asked.await()
            files.keys.toList()
        }
        show()
        chooseBackup()
        await { viewModel.state.value.working }
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        asked.countDown()
        await { !viewModel.state.value.working }
        assertNull(viewModel.state.value.backups)
    }

    @Test
    fun backupsSavedInTheSameMinuteShowTheirSeconds() {
        fun name(time: String) = "rp6-dock-doctor-backup-20270102-$time.json"
        val labels =
            backupLabels(
                listOf(name("090005"), name("090010"), name("091500"), "from my pc.json"),
            ).values.toList()
        assertTrue(labels.toString(), ":00:05" in labels[0] && ":00:10" in labels[1])
        assertFalse(labels.toString(), ":15:00" in labels[2])
        assertEquals("from my pc.json", labels[3])
    }

    @Test
    fun withNoBackupsTheListSaysSoAndCloses() {
        show()
        chooseBackup()
        await { viewModel.state.value.backups != null }
        assertEquals(1, dialogShows(text(R.string.settings_no_backups, DOWNLOAD_FOLDER)).size)
        inDialog(R.string.settings_cancel).performClick()
        await { viewModel.state.value.backups == null }
    }

    @Test
    fun aFolderThatCannotBeReadIsAnErrorNotAnEmptyList() {
        listing = { error("no answer") }
        show()
        chooseBackup()
        await {
            text(R.string.settings_result_could_not_list_backups) in
                viewModel.state.value.result
                    .orEmpty()
        }
        assertNull(viewModel.state.value.backups)
    }

    @Test
    fun theBluetoothReconnectSwitchSavesItsChoice() {
        show()
        await { viewModel.state.value.dockPad.masterEnabled }
        reconnectRow().assertIsOn().performClick()

        await { !viewModel.state.value.dockPad.bluetoothReconnect }

        assertFalse(settings.getSettings().bluetoothReconnect)
        reconnectRow().assertIsOff()
    }

    @Test
    fun theBluetoothReconnectSwitchIsOffLimitsWhileTheAppIsOff() {
        appOn = false
        show()
        await { !viewModel.state.value.dockPad.masterEnabled }

        reconnectRow().assertIsNotEnabled()
    }

    @Test
    fun resetAsksFirstAndCancellingDoesNothing() {
        show()
        button(R.string.settings_reset).performClick()
        compose.onNodeWithText(text(R.string.settings_reset_confirm_title)).assertExists()

        inDialog(R.string.settings_cancel).performClick()

        compose.onNodeWithText(text(R.string.settings_reset_confirm_title)).assertDoesNotExist()
        assertEquals(0, resets)
    }

    @Test
    fun aResetThatWorksClosesTheDialog() {
        show()
        button(R.string.settings_reset).performClick()

        inDialog(R.string.settings_reset).performClick()

        await { viewModel.state.value.result != null }
        compose.onNodeWithText(text(R.string.settings_reset_confirm_title)).assertDoesNotExist()
        assertEquals(1, resets)
    }

    @Test
    fun aResetThatFailsSaysWhyInTheDialogAndALaterDialogStartsClean() {
        resetResult = PrivilegedResult.Failed(PrivilegedError.ResetBlocked(RestoreStep.DockExtras))
        show()
        button(R.string.settings_reset).performClick()

        inDialog(R.string.settings_reset).performClick()

        await { viewModel.state.value.resetError != null }
        val why = viewModel.state.value.resetError!!
        assertTrue(dialogShows(why).isNotEmpty())

        inDialog(R.string.settings_cancel).performClick()
        button(R.string.settings_reset).performClick()
        assertTrue(dialogShows(why).isEmpty())
        assertTrue(dialogShows(text(R.string.settings_this_restores_stock_then_restores)).isNotEmpty())
    }

    @Test
    fun logsAreClearedOnlyAfterConfirming() {
        show()
        button(R.string.settings_clear).performClick()
        inDialog(R.string.settings_cancel).performClick()
        assertEquals(0, clears)

        button(R.string.settings_clear).performClick()
        inDialog(R.string.settings_clear).performClick()

        await { clears == 1 }
        compose.onNodeWithText(text(R.string.settings_clear_logs_confirm_title)).assertDoesNotExist()
    }

    @Test
    fun sharingOpensTheShareSheetWithTheReport() {
        show()

        button(R.string.settings_share).performClick()
        await { viewModel.state.value.result != null }

        val chooser = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("text/plain", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun theStatusNotificationRowOpensNotificationSettings() {
        show()
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.settings_status_notification)).performScrollTo().performClick()
        compose.waitForIdle()

        val opened = shadowOf(compose.activity).nextStartedActivity
        assertNotNull(opened)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.action)
    }

    @Test
    fun anAdvancedExtraSaysItNeedsTheExtrasSwitchAndCanStillBeChosen() {
        show()
        val description = text(R.string.settings_advanced_needs_extras, "Does an example thing.")
        await { compose.onAllNodesWithText(description).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Example extra").performScrollTo().performClick()

        await { settings.getSettings().enabledSystemExtraIds == listOf("example") }
    }

    @Test
    fun licensesOpenFromAboutAndBackReturnsToTheButton() {
        show()

        compose.onNodeWithTag(TestIds.LICENSES).performScrollTo().performClick()

        compose.onNodeWithText(text(R.string.settings_status_notification)).assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.help_back)).assertExists()
        val firstParagraph = readLicenses(RuntimeEnvironment.getApplication()).substringBefore("\n\n")
        compose.onNodeWithText(firstParagraph).assertExists()

        compose.onNodeWithContentDescription(text(R.string.help_back)).performClick()
        await { compose.onAllNodes(hasTestTag(TestIds.LICENSES) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aTurnOffThatDidNotFinishListsEachStepUntilDismissed() {
        turnOffReport =
            UndoSystemChanges.Report(
                listOf(
                    UndoSystemChanges.Step(RestoreStep.StopForwarding, true, RestoreDetail.NoForwardingProcess),
                    UndoSystemChanges.Step(RestoreStep.HiddenControllers, false, RestoreDetail.ControllersStillHidden),
                ),
            )
        show()

        compose.runOnIdle { viewModel.setMasterEnabled(false) }
        await { viewModel.state.value.undoReport != null }

        compose.onNodeWithText(text(R.string.settings_turn_off_did_not_finish)).assertExists()
        assertTrue(dialogShows(text(R.string.settings_restore_run_again)).isNotEmpty())

        inDialog(R.string.settings_done).performClick()

        compose.onNodeWithText(text(R.string.settings_turn_off_did_not_finish)).assertDoesNotExist()
    }
}
