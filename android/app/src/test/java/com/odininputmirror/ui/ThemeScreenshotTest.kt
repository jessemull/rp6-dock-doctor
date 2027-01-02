package com.odininputmirror.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.captureRoboImage
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.data.AndroidMirrorSettingsRepository
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.usecase.UndoSystemChanges
import com.odininputmirror.forgetPublishedState
import com.odininputmirror.ui.profile.Header
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import com.odininputmirror.ui.profile.padPicker
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Golden images of screens in dark, then in light after the setting changes with the screen open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class ThemeScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Application = RuntimeEnvironment.getApplication()
    private var dark by mutableStateOf(true)
    private lateinit var inputMode: InputModeManager

    // Buttons take no focus in touch mode, which is where a test starts. A dialog opens in the mode set here;
    // the activity is already open by now, so focus() moves it.
    @Before
    fun useAController() {
        // Other tests publish to the same store.
        forgetPublishedState()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @After
    fun cleanUp() {
        forgetPublishedState()
        // The mode outlives the test, and the other screenshots start in touch mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            inputMode = LocalInputModeManager.current
            DockDoctorTheme(dark) {
                CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                }
            }
        }
        settle()
    }

    private fun focus(node: SemanticsNodeInteraction) {
        compose.runOnUiThread { inputMode.requestInputMode(InputMode.Keyboard) }
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        node.assertIsFocused()
    }

    private fun settle() {
        compose.waitForIdle()
        // Past the focus anchor's retries.
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    private fun capture(
        name: String,
        node: () -> SemanticsNodeInteraction = { compose.onRoot() },
    ) {
        node().captureRoboImage("src/test/screenshots/$name.png")
        dark = false
        settle()
        node().captureRoboImage("src/test/screenshots/${name}_light.png")
    }

    private fun controllers() = ControllersViewModel(context, InputMirrorGraph(context, false), Dispatchers.Unconfined)

    @Test
    fun controllersTab() {
        MirrorStateStore.publish(
            devices =
                listOf(
                    ControllerDevice("Retroid Pocket Controller", "/dev/input/event7", "builtin", 1, isInternal = true),
                    ControllerDevice("Couch Pad", "/dev/input/event9", "guid", 2, stableId = "uniq/serial-1"),
                ),
            status = InputMirrorGraph(context, false).getMirrorStatus(running = false),
        )
        val viewModel = controllers()
        show { ControllersScreen(viewModel, onMapButtons = {}, promptToMap = false) }
        capture("controllers")
    }

    @Test
    fun batteries() {
        show {
            Row(Modifier.testTag("batteries").padding(8.dp), Arrangement.spacedBy(8.dp)) {
                listOf(100, 51, 50, 16, 15, null).forEach { BatteryIcon(it) }
            }
        }
        capture("batteries") { compose.onNodeWithTag("batteries") }
    }

    @Test
    fun settingsTab() {
        val viewModel =
            SettingsViewModel(
                appContext = context,
                deps =
                    SettingsDependencies(
                        settingsRepository = AndroidMirrorSettingsRepository(context),
                        buildReport = { "report" },
                        clearLogs = {},
                        wakeSupervisor = {},
                        resetProduct = { PrivilegedResult.Ok(Unit) },
                        turnOff = { UndoSystemChanges.Report(emptyList()) },
                        backup = NoBackup,
                        loadInstalledApps = { emptyList() },
                        loadDockPad = { DockPadSettingsUiState() },
                        diagnosticsCacheDir = context.cacheDir.resolve("diagnostics"),
                    ),
            )
        show { SettingsPane(MirrorUiState(loading = false, enabled = true), viewModel, onSelectBuiltIn = {}) }
        capture("settings")
    }

    @Test
    fun setupOptionsStep() {
        val viewModel = controllers()
        show {
            SetupWizardScreen(
                returningUser = false,
                mirror = MirrorUiState(serviceStatus = PrivilegedServiceStatus.Available),
                onDockController = {},
                gestures = GestureActions({}, {}, {}, {}),
                controllersViewModel = viewModel,
                onMapButtons = {},
                covered = false,
                onFinished = {},
                onSkip = {},
            )
        }
        compose.onNodeWithText("Get Started").performClick()
        settle()
        capture("wizard_options")
    }

    @Test
    fun resetDialogWithItsButtonFocused() {
        show { SettingsTooNewDialog(busy = false) {} }
        focus(compose.onNodeWithTag(TestIds.DIALOG_CONFIRM))
        capture("reset_dialog") { compose.onNode(isDialog()) }
    }

    @Test
    fun renameBoxWithSaveFocused() {
        show {
            RenameDialog(
                RenameTarget("uniq/aa", "Couch Pad", "Xbox Wireless Controller"),
                onRename = {},
                onDismiss = {},
            )
        }
        focus(compose.onNodeWithTag(TestIds.DIALOG_CONFIRM))
        capture("rename_dialog") { compose.onNode(isDialog()) }
    }

    @Test
    fun togglesFocusedFilledButtonAndNumberBoxes() {
        show {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (checked in listOf(true, false)) {
                        for (enabled in listOf(true, false)) FixedToggle(checked, enabled) {}
                    }
                }
                RowAction("Next", onClick = {}, filled = true)
                RowAction("Done", onClick = {}, filled = true)
                NumberValueRow("Delay", "On", 500, disabled = false, onChange = {}, tag = "on")
                NumberValueRow("Delay", "Off", 500, disabled = true, onChange = {}, tag = "off")
            }
        }
        focus(compose.onNodeWithText("Next"))
        capture("controls")
    }

    @Test
    fun railWithAnotherTabFocused() {
        show { LeftRail(RailTab.Dock, {}, emptyMap(), {}, Modifier.testTag("rail")) }
        focus(compose.onNodeWithTag(TestIds.rail(RailTab.Controllers.name)))
        capture("rail") { compose.onNodeWithTag("rail") }
    }

    /** The line under the title stands as close with the select as without it. */
    @Test
    fun mappingTitleWithAndWithoutTheSelect() {
        val pads = listOf(SetupPadChoice(1, "8BitDo N30 Pro 2"), SetupPadChoice(2, "Xbox Wireless Controller"))
        show {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Header(
                    title = pads[0].name,
                    subtitle = "With the select",
                    titleContent = padPicker(pads[0].name, pads, 1, {}, enabled = true),
                )
                Header(title = pads[1].name, subtitle = "On its own")
            }
        }
        focus(compose.onNodeWithText(pads[0].name))
        capture("mapping_title")
    }
}
