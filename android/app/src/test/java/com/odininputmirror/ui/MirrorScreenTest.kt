package com.odininputmirror.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.appGraph
import com.odininputmirror.data.BatteryReading
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.PadBatteries
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.forgetPublishedState
import com.odininputmirror.ui.profile.PRESET_FIELD_TAG
import com.odininputmirror.ui.profile.RESET_CONFIRM_TAG
import com.odininputmirror.ui.profile.RESET_FOOTER_TAG
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import com.odininputmirror.ui.profile.presetTag
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import kotlin.coroutines.CoroutineContext

/** The app's shell: what it shows before, during and after setup, and where the rail leads. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class MirrorScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph: InputMirrorGraph = context.appGraph
    private val store = ViewModelStore()
    private val bridge = GamepadBridge()
    private val calls = mutableListOf<String>()
    private var service = PrivilegedServiceStatus.Available
    private var setupSaveFails = false
    private var resetFails = false

    // The view model's background reads, held until a test lets them run.
    private val held = ArrayDeque<Runnable>()
    private val io =
        object : CoroutineDispatcher() {
            override fun dispatch(
                context: CoroutineContext,
                block: Runnable,
            ) {
                synchronized(held) { held.addLast(block) }
            }
        }

    private lateinit var viewModel: MirrorViewModel

    @Before
    fun forgetTheLastPublishedReading() = forgetPublishedState()

    @After
    fun clear() = store.clear()

    private fun text(
        @StringRes id: Int,
    ) = context.getString(id)

    private fun show(setupCompleted: Boolean = true) {
        graph.settingsRepository.setSetupCompleted(setupCompleted)
        val deps =
            MirrorDependencies(
                privilegedStatus = { service },
                setHomeAsBack = { calls += "homeAsBack $it" },
                setSelectR1Home = { calls += "home $it" },
                setVirtualMouse = { calls += "mouse $it" },
                setSelectL1Back = { calls += "back $it" },
                setDockController = { calls += "dockController $it" },
                setManualInternalController = { _, _ -> },
                setSetupCompleted = {
                    if (setupSaveFails) error("disk full")
                    calls += "setupCompleted $it"
                },
                resetProduct = {
                    check(!resetFails) { "disk full" }
                    calls += "reset"
                    PrivilegedResult.Ok(Unit)
                },
            )
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    MirrorViewModel(context, graph, io, deps) as T
            }
        viewModel = ViewModelProvider(store, factory)[MirrorViewModel::class.java]
        compose.setContent {
            DockDoctorTheme {
                CompositionLocalProvider(LocalGamepadBridge provides bridge) { MirrorScreen(viewModel) }
            }
        }
        compose.waitForIdle()
    }

    private fun runNext(index: Int = 0): Boolean {
        val task = synchronized(held) { if (index < held.size) held.removeAt(index) else null }
        task?.run()
        compose.waitForIdle()
        return task != null
    }

    private fun drain() {
        while (runNext()) Unit
    }

    private fun start(setupCompleted: Boolean = true) {
        show(setupCompleted)
        drain()
    }

    private fun tap(value: String) {
        compose.onNodeWithText(value).performClick()
        compose.waitForIdle()
    }

    private fun tap(
        @StringRes id: Int,
    ) = tap(text(id))

    private fun tab(tab: RailTab) {
        compose.onNode(isSelectable() and hasText(text(tab.label))).performClick()
        compose.waitForIdle()
    }

    private fun shown(value: String) = compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(value: String) = compose.waitUntil(WAIT_MS) { shown(value) }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun publish(change: (MirrorStatus) -> MirrorStatus) {
        compose.runOnUiThread { viewModel.applyStatus(change(graph.getMirrorStatus(running = false)), emptyList()) }
        compose.waitForIdle()
    }

    @Test
    fun exitAtTheBottomOfTheRailClosesTheScreenAndChangesNothing() {
        start()

        tap(R.string.app_rail_exit)
        drain()

        assertTrue(compose.activity.isFinishing)
        assertEquals(emptyList<String>(), calls)
        assertTrue(graph.settingsRepository.getSettings().masterEnabled)
        assertNull(shadowOf(context).nextStoppedService)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theDPadWalksDownFromTheLastTabToExitAndPressesIt() {
        start()
        val help = compose.onNode(isSelectable() and hasText(text(RailTab.Help.label)))

        help.requestFocus().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText(text(R.string.app_rail_exit)).assertIsFocused()
        compose.onNodeWithText(text(R.string.app_rail_exit)).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()

        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun theRailIsHeadedByTheAppsNameWithItsFirstWordColoured() {
        start()

        val title =
            compose
                .onNode(isHeading() and hasText(text(R.string.app_rail_title)))
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()

        val coloured = title.spanStyles.single()
        assertEquals("Dock", title.text.substring(coloured.start, coloured.end))
    }

    @Test
    fun nothingButTheUnsupportedNoticeShowsBeforeSettingsAreRead() {
        service = PrivilegedServiceStatus.AccessDenied
        show()

        // The service check is queued behind the settings read; only it is let through.
        runNext(1)

        compose.onNodeWithText(text(R.string.mirror_access_denied)).assertExists()
        compose.onNodeWithText("Share Report").assertExists()
        compose.onNodeWithText(text(R.string.app_rail_dock)).assertDoesNotExist()
    }

    @Test
    fun settingsFromANewerVersionCanBeResetBeforeAnythingElseIsRead() {
        show()
        publish { it.copy(settingsTooNew = true) }

        tap(R.string.mirror_reset_settings)
        drain()

        assertEquals(listOf("reset"), calls)
    }

    @Test
    fun aResetThatFailsIsSaidInItsDialog() {
        resetFails = true
        start()
        publish { it.copy(settingsTooNew = true) }

        tap(R.string.mirror_reset_settings)
        drain()

        compose.onNodeWithText(text(R.string.mirror_could_not_reset_the_settings)).assertExists()
    }

    @Test
    fun anExtrasProblemReachesTheExtrasTab() {
        start()
        compose.runOnUiThread { MirrorStateStore.publishExtrasProblems(listOf(PackProblem.RestoreFailed)) }

        tab(RailTab.Extras)

        compose.onNodeWithText("System extras need attention", substring = true).assertExists()
    }

    @Test
    fun aMissingServiceAndNewerSettingsAreBothSaidOverTheTabs() {
        service = PrivilegedServiceStatus.Unresponsive
        show()
        runNext()
        runNext()

        compose.onNodeWithText(text(R.string.mirror_service_not_responding)).assertExists()
        publish { it.copy(settingsTooNew = true) }
        tap(R.string.mirror_reset_settings)
        drain()

        assertEquals(listOf("reset"), calls)
    }

    @Test
    fun theFirstRunOpensSetupAndSkippingItStoresThat() {
        start(setupCompleted = false)
        compose.onNodeWithText(text(R.string.setup_wizard_welcome)).assertExists()

        tap(R.string.setup_wizard_skip)
        tap(R.string.setup_wizard_leave)
        drain()

        assertEquals(listOf("setupCompleted true"), calls)
        compose.onNodeWithText(text(R.string.setup_wizard_welcome)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.dock_dock_options)).assertExists()
    }

    @Test
    fun aSkipThatCannotBeStoredStaysInSetupAndSaysSo() {
        setupSaveFails = true
        start(setupCompleted = false)

        tap(R.string.setup_wizard_skip)
        tap(R.string.setup_wizard_leave)
        drain()

        waitFor(text(R.string.setup_wizard_could_not_save_try_again))
        compose.onNodeWithText(text(R.string.setup_wizard_welcome)).assertExists()
    }

    @Test
    fun finishingSetupTurnsTheAppOnAndLeavesTheWizard() {
        graph.settingsRepository.setMasterEnabled(false)
        start(setupCompleted = false)

        tap(R.string.setup_wizard_get_started)
        tap(R.string.setup_wizard_next)
        tap(R.string.setup_wizard_next)
        tap(R.string.settings_done)

        compose.waitUntil(WAIT_MS) { shown(text(R.string.dock_dock_options)) && !shown(text(R.string.settings_done)) }
        assertTrue(graph.settingsRepository.getSettings().masterEnabled)
        assertTrue(graph.settingsRepository.getSettings().setupCompleted)
    }

    @Test
    fun notificationSettingsThatWillNotOpenAreReportedInSetup() {
        start(setupCompleted = false)
        tap(R.string.setup_wizard_get_started)
        waitFor(text(R.string.setup_wizard_turn_on))
        // No settings screen is installed, so starting one fails.
        shadowOf(context).checkActivities(true)

        compose.onNodeWithText(text(R.string.setup_wizard_turn_on)).performScrollTo()
        tap(R.string.setup_wizard_turn_on)

        waitFor(text(R.string.settings_could_not_open_notification_settings))
    }

    @Test
    fun setupStillShowsTheBlockingNotices() {
        start(setupCompleted = false)

        publish { it.copy(settingsTooNew = true) }
        tap(R.string.mirror_reset_settings)
        drain()

        assertEquals(listOf("reset"), calls)
    }

    @Test
    fun setupSaysTheServiceIsNotAnswering() {
        service = PrivilegedServiceStatus.Unresponsive
        show(setupCompleted = false)
        runNext()
        runNext()

        // Once in the welcome step and once as the blocking notice's title.
        assertEquals(
            2,
            compose.onAllNodesWithText(text(R.string.mirror_service_not_responding)).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun setupCanBeReopenedFromTheDockTabAndReadsAsAReview() {
        start()

        compose.onNode(hasClickAction() and hasText(text(R.string.dock_setup))).performScrollTo().performClick()
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.setup_wizard_review_setup)).assertExists()
        tap(R.string.settings_cancel)
        tap(R.string.setup_wizard_leave)
        drain()
        compose.onNodeWithText(text(R.string.setup_wizard_review_setup)).assertDoesNotExist()
    }

    @Test
    fun eachRailTabOpensItsPane() {
        start()

        listOf(
            RailTab.Gestures to R.string.gestures_home_as_back,
            RailTab.Controllers to R.string.help_settings_connect_controllers,
            RailTab.Extras to R.string.extras_enable_extras,
            RailTab.Emulators to R.string.emulators_add_app,
            RailTab.Settings to R.string.settings_clear_logs,
            RailTab.Help to R.string.help_what_this_app_is,
            RailTab.Dock to R.string.dock_dock_options,
        ).forEach { (tab, expected) ->
            tab(tab)
            compose.onNode(isSelectable() and hasText(text(tab.label))).assertIsSelected()
            waitFor(text(expected))
        }
    }

    @Test
    fun openingATabThatShowsBatteriesReadsOldLevelsAgain() {
        var now = 0L
        var asked = 0
        val batteries =
            PadBatteries(
                read = { BatteryReading.Level(80).also { asked++ } },
                background = { it.run() },
                nowMs = { now },
            )
        batteries.connected(listOf("uniq/aa:bb:cc:12:34:56"), keepFresh = false)
        val field = InputMirrorGraph::class.java.getDeclaredField("padBatteries").apply { isAccessible = true }
        val real = field.get(graph)
        field.set(graph, batteries)
        try {
            start()
            for ((tab, reads) in listOf(RailTab.Gestures to 0, RailTab.Controllers to 1, RailTab.Dock to 1)) {
                now += PadBatteries.SHOWN_MS
                asked = 0
                tab(tab)
                assertEquals(tab.name, reads, asked)
            }

            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            now += PadBatteries.SHOWN_MS
            asked = 0
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            assertEquals("back in the app", 1, asked)
        } finally {
            field.set(graph, real)
        }
    }

    @Test
    fun theDockAndGestureSwitchesAreStored() {
        start()

        tap(R.string.dock_use_retroid_controls_when_docked)
        drain()
        tab(RailTab.Gestures)
        tap(R.string.gestures_home_as_back)
        drain()

        assertEquals("dockController ${DockController.BuiltIn}", calls.first())
        assertTrue(calls.last().startsWith("homeAsBack"))

        // Each switch reaches its own setting.
        listOf(
            R.string.gestures_select_r1_home to "home ",
            R.string.gestures_select_l1_back to "back ",
            R.string.gestures_virtual_mouse to "mouse ",
        ).forEach { (label, call) ->
            tap(label)
            drain()
            assertTrue("${calls.last()} for $call", calls.last().startsWith(call))
        }
    }

    @Test
    fun addingTheTileWithNoStatusBarServiceSaysItWasNotAdded() {
        start()
        shadowOf(context).removeSystemService(Context.STATUS_BAR_SERVICE)

        compose.onNodeWithText(text(R.string.dock_add_tile)).performScrollTo()
        tap(R.string.dock_add_tile)

        waitFor(text(R.string.dock_tile_not_added))
    }

    @Test
    fun comingBackToTheAppReadsTheSettingsAgain() {
        graph.settingsRepository.setHomeAsBackEnabled(false)
        start()
        graph.settingsRepository.setHomeAsBackEnabled(true)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        // No supervisor runs here, so the screen reads for itself once it has waited for one.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        drain()

        assertTrue(viewModel.state.value.homeAsBack)
    }

    // The supervisor reads the controllers again when it is woken, so closing a screen must not wake it.
    @Test
    fun closingSetupIsNotAReturnToTheApp() {
        graph.settingsRepository.setHomeAsBackEnabled(false)
        start()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        drain()
        compose.onNode(hasClickAction() and hasText(text(R.string.dock_setup))).performScrollTo().performClick()
        compose.waitForIdle()
        graph.settingsRepository.setHomeAsBackEnabled(true)

        tap(R.string.settings_cancel)
        tap(R.string.setup_wizard_leave)
        drain()
        compose.onNodeWithText(text(R.string.dock_dock_options)).assertExists()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        drain()

        assertFalse(viewModel.state.value.homeAsBack)
    }

    @Test
    fun theWindowGainingFocusIsHandledAndFaceKeysAreReloadable() {
        start()
        tab(RailTab.Gestures)
        // Compose takes a cleared focus straight back, so it goes to a view outside the screen.
        compose.runOnUiThread {
            val elsewhere = View(compose.activity).apply { isFocusableInTouchMode = true }
            compose.activity.addContentView(elsewhere, ViewGroup.LayoutParams(1, 1))
            assertTrue(elsewhere.requestFocus())
        }
        compose.waitForIdle()
        compose.onAllNodes(isFocused()).assertCountEquals(0)

        assertNotNull(bridge.reloadFaceKeys)
        val onWindowFocused = bridge.onWindowFocused
        assertNotNull(onWindowFocused)
        compose.runOnUiThread { onWindowFocused!!.invoke() }
        compose.waitForIdle()

        compose.onNode(isSelectable() and hasText(text(RailTab.Gestures.label))).assertIsFocused()
    }

    @Test
    fun aControllerThatIsNotThereClosesSetupAndSaysWhy() {
        start()

        compose.runOnUiThread { viewModel.openControllerSetup() }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.controller_setup_reading_the_controller)).assertExists()
        drain()

        waitFor(text(R.string.mirror_turn_this_controller_on))
        compose.onNodeWithText(text(R.string.dock_dock_options)).assertExists()
    }

    @Test
    fun setupOpensOverTheWizardToo() {
        start(setupCompleted = false)

        compose.runOnUiThread { viewModel.openControllerSetup() }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.controller_setup_close)).performClick()
        drain()
        compose.onNodeWithText(text(R.string.controller_setup_close)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.setup_wizard_welcome)).assertExists()
    }

    // Player 2 of a running mirror: its controls are known without reading any hardware.
    private fun openPlayerTwo() {
        val id = "uniq/two"
        graph.runtimeRepository.saveStarted(
            MirrorStartRequest("/dev/input/event1", "/dev/input/event0", false, false),
            SystemClock.elapsedRealtime(),
        )
        graph.runtimeRepository.setExpectedRunning(true)
        graph.runtimeRepository.saveStartedExtraPads(
            listOf(ExtraPadSlot(2, "/dev/input/event9", sourceStableId = id)),
        )
        start()
        val pad =
            ControllerDevice(
                "Second Pad",
                "/dev/input/event9",
                "pad",
                2,
                mappingKey = MappingKey("2dc8:6101/$id"),
                stableId = id,
            )
        compose.runOnUiThread {
            viewModel.applyStatus(graph.getMirrorStatus(running = false), listOf(pad))
            viewModel.openControllerSetup(2)
        }
        compose.waitUntil(WAIT_MS) {
            runNext()
            viewModel.controllerTest.state.value.open &&
                viewModel.remapEditor.state.value.rows
                    .isNotEmpty()
        }
        drain()
    }

    @Test
    fun theSetupScreensChoicesReachTheOpenController() {
        openPlayerTwo()
        compose.onNodeWithText("Second Pad").assertExists()
        compose.onNodeWithText(text(R.string.mapping_blocker_test_needs_forwarding)).assertExists()

        compose.onNodeWithTag(PRESET_FIELD_TAG).performClick()
        compose.onNodeWithTag(presetTag(1)).performClick()
        compose.waitForIdle()
        assertTrue(
            viewModel.remapEditor.state.value.remaps.map
                .isNotEmpty(),
        )

        compose.onNodeWithTag(RESET_FOOTER_TAG).performClick()
        compose.onNodeWithTag(RESET_CONFIRM_TAG).performClick()
        compose.waitUntil(WAIT_MS) {
            runNext()
            viewModel.controllerTest.state.value.message == text(R.string.mirror_back_to_default_the_controller)
        }
        assertTrue(
            viewModel.remapEditor.state.value.remaps.map
                .isEmpty(),
        )
    }

    @Test
    fun aNameGivenOnTheMappingScreenStaysInItsTitleAfterTheControllerDrops() {
        graph.settingsRepository.setControllerSlotIds(listOf("", "uniq/two", "", ""), listOf("", "Second Pad", "", ""))
        openPlayerTwo()
        compose.onNodeWithTag(TestIds.SETUP_RENAME).performClick()
        compose.waitForIdle()
        compose.runOnUiThread { nameField(ShadowDialog.getLatestDialog().window!!.decorView)!!.setText("Blue Pad") }
        compose.onNodeWithTag(TestIds.DIALOG_CONFIRM).performClick()
        drain()

        assertEquals(mapOf("uniq/two" to "Blue Pad"), graph.padNames.all())
        compose.onNodeWithText("Blue Pad").assertExists()

        publish { it }
        compose.onNodeWithText("Blue Pad").assertExists()
        compose.onNodeWithText("Second Pad").assertDoesNotExist()
    }

    private fun nameField(view: View): EditText? =
        when (view) {
            is EditText -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { nameField(view.getChildAt(it)) }
            else -> null
        }

    @Test
    fun pressToMapOpensForTheControllerAndBackLeavesIt() {
        openPlayerTwo()

        // The button is off without forwarding, so ask the way it would.
        compose.runOnUiThread { viewModel.mapControls() }
        compose.waitUntil(WAIT_MS) {
            runNext()
            viewModel.mappingWizard.state.value
                .let { it.open && !it.loading }
        }
        back()
        compose.waitUntil(WAIT_MS) {
            runNext()
            !viewModel.mappingWizard.state.value.open
        }

        compose.onNodeWithText(text(R.string.controller_setup_map_all)).assertExists()
    }

    @Test
    fun closingSetupReturnsToTheTabs() {
        openPlayerTwo()
        compose.onNodeWithText(text(R.string.controller_setup_close)).requestFocus()

        tap(R.string.controller_setup_close)
        compose.waitUntil(WAIT_MS) {
            runNext()
            !viewModel.state.value.setupShown
        }

        compose.onNodeWithText(text(R.string.dock_dock_options)).assertExists()
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
