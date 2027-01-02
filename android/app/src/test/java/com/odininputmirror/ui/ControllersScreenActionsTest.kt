package com.odininputmirror.ui

import android.app.Application
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.forgetPublishedState
import com.odininputmirror.ui.profile.RETROID_POCKET_6
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.InputDeviceBuilder
import org.robolectric.shadows.ShadowDialog

/** The Controllers tab wired to its view model: the map prompt, a pressed pad and Bluetooth. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RETROID_POCKET_6)
class ControllersScreenActionsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Application = RuntimeEnvironment.getApplication()
    private val graph = InputMirrorGraph(context, false)
    private val bridge = GamepadBridge()
    private val mapped = mutableListOf<Int>()
    private val pad =
        ControllerDevice("Couch Pad", "/dev/input/event9", "guid", 2, stableId = "uniq/serial-1")

    // The handheld always lists its own pad; without it no controller is offered.
    private val builtIn =
        ControllerDevice("Retroid Pocket Controller", "/dev/input/event7", "builtin", 1, isInternal = true)

    private fun text(
        id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    @Before
    fun publishTheConnectedPad() {
        MirrorStateStore.publish(devices = listOf(builtIn, pad), status = graph.getMirrorStatus(running = false))
    }

    @After
    fun forgetThePad() = forgetPublishedState()

    @Test
    fun noPadIsOfferedWhileNoBuiltInOneIsListed() {
        MirrorStateStore.publish(devices = listOf(pad), status = graph.getMirrorStatus(running = false))
        val viewModel = show()

        compose.waitForIdle()
        assertEquals(emptyList<ControllerDevice>(), viewModel.state.value.connectedExternals)
    }

    @Test
    fun aFailedBluetoothRestartIsSaidOnTheTab() {
        MirrorStateStore.publishBluetoothRestartFailed(true)
        show()

        compose.onNodeWithText(text(R.string.controllers_bluetooth_restart_failed)).assertExists()
    }

    private fun show(): ControllersViewModel {
        val viewModel = ControllersViewModel(context, graph, Dispatchers.Unconfined)
        compose.setContent {
            DockDoctorTheme {
                CompositionLocalProvider(LocalGamepadBridge provides bridge) {
                    ControllersScreen(viewModel, onMapButtons = { mapped += it }, promptToMap = true)
                }
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    private fun click(label: String) = compose.onAllNodes(hasText(label) and hasClickAction()).onFirst().performClick()

    private fun inDialog(label: String) =
        compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

    private fun assignSecondSlot() {
        compose
            .onNode(hasText(text(R.string.controllers_controller, 2)))
            .assertExists()
        val selects = compose.onAllNodes(hasText(text(R.string.controllers_choose_a_controller)) and hasClickAction())
        selects[1].performScrollTo().performClick()
        click("Couch Pad")
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose
                .onAllNodes(hasText(text(R.string.setup_wizard_map_buttons_body)))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun assigningAPadOffersToMapIt() {
        show()
        assignSecondSlot()

        inDialog(text(R.string.setup_wizard_map))

        assertEquals(listOf(2), mapped)
        compose.onNodeWithText(text(R.string.setup_wizard_map_buttons_body)).assertDoesNotExist()
    }

    @Test
    fun aNameTypedOnTheTabIsSavedAndShown() {
        graph.settingsRepository.setControllerSlotIds(
            listOf("uniq/serial-1", "", "", ""),
            listOf("Couch Pad", "", "", ""),
        )
        val viewModel = show()

        compose.onNodeWithContentDescription(text(R.string.controllers_rename_open, 1)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.runOnUiThread { nameField().setText("Blue Pad") }
        compose.onNodeWithTag(TestIds.DIALOG_CONFIRM).performClick()
        compose.waitForIdle()

        assertEquals(mapOf("uniq/serial-1" to "Blue Pad"), graph.padNames.all())
        assertEquals(
            "Blue Pad",
            viewModel.state.value.rows[0]
                .displayName,
        )
        compose.onNodeWithTag(TestIds.DIALOG_RENAME).assertDoesNotExist()
    }

    @Test
    fun anOpenRenameBoxComesBackWithItsTextAfterARestartOfTheScreen() {
        graph.settingsRepository.setControllerSlotIds(
            listOf("uniq/serial-1", "", "", ""),
            listOf("Couch Pad", "", "", ""),
        )
        val viewModel = ControllersViewModel(context, graph, Dispatchers.Unconfined)
        val restarts = StateRestorationTester(compose)
        restarts.setContent { DockDoctorTheme { ControllersScreen(viewModel) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(text(R.string.controllers_rename_open, 1)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.runOnUiThread { nameField().setText("Blue Pad") }

        restarts.emulateSavedInstanceStateRestore()

        assertEquals("Blue Pad", nameField().text.toString())
        compose.onNodeWithTag(TestIds.DIALOG_CONFIRM).performClick()
        assertEquals(mapOf("uniq/serial-1" to "Blue Pad"), graph.padNames.all())
    }

    private fun nameField(view: View = ShadowDialog.getLatestDialog().window!!.decorView): EditText =
        checkNotNull(findField(view))

    private fun findField(view: View): EditText? =
        when (view) {
            is EditText -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findField(view.getChildAt(it)) }
            else -> null
        }

    @Test
    fun theMapOfferCanBeDeclined() {
        show()
        assignSecondSlot()

        inDialog(text(R.string.setup_wizard_not_now))

        assertEquals(emptyList<Int>(), mapped)
        compose.onNodeWithText(text(R.string.setup_wizard_map_buttons_body)).assertDoesNotExist()
    }

    @Test
    fun aButtonPressOnAnUnassignedPadNamesIt() {
        show()
        val device =
            InputDeviceBuilder
                .newBuilder()
                .setName("Couch Pad")
                .setControllerNumber(2)
                .build()

        compose.runOnIdle { bridge.padPressListener!!.invoke(device) }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.controllers_you_pressed_it_is_not, "Couch Pad")).assertExists()
    }

    @Test
    fun theBluetoothButtonOpensTheSystemSettings() {
        show()

        click(text(R.string.controllers_bluetooth))

        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, shadowOf(compose.activity).nextStartedActivity.action)
    }
}
