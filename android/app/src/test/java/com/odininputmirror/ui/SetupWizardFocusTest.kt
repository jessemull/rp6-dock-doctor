package com.odininputmirror.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Where the controller lands after each page of setup. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class SetupWizardFocusTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Application = RuntimeEnvironment.getApplication()

    private var serviceStatus by mutableStateOf<PrivilegedServiceStatus?>(PrivilegedServiceStatus.Available)

    private fun show() {
        val controllers = ControllersViewModel(context, InputMirrorGraph(context, false), Dispatchers.Unconfined)
        compose.setContent {
            DockDoctorTheme {
                SetupWizardScreen(
                    returningUser = false,
                    mirror = MirrorUiState(serviceStatus = serviceStatus),
                    onDockController = {},
                    onHomeAsBack = {},
                    onComboKill = {},
                    onVirtualMouse = {},
                    controllersViewModel = controllers,
                    onMapButtons = {},
                    onFinished = {},
                    onSkip = {},
                )
            }
        }
        settle()
    }

    private fun settle() {
        // The first wait lets the click recompose, so the clock then runs what that page starts.
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun pressA(on: String) {
        compose.onNodeWithText(on).requestFocus()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        settle()
    }

    private fun assertFocused(text: String) {
        val focused = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        check(focused.any { "[$text]" in it }) { "expected focus on $text, was $focused" }
    }

    @Test
    fun everyPageForwardLandsOnItsPrimaryButton() {
        show()
        assertFocused("Get Started")
        pressA("Get Started")
        assertFocused("Next")
        pressA("Next")
        assertFocused("Next")
        pressA("Next")
        assertFocused("Done")
    }

    @Test
    fun getStartedTakesTheFocusWhenTheServiceAnswersLate() {
        serviceStatus = null
        show()
        assertFocused("Skip")
        serviceStatus = PrivilegedServiceStatus.Available
        settle()
        assertFocused("Get Started")
    }

    @Test
    fun everyPageBackLandsOnItsPrimaryButtonToo() {
        show()
        pressA("Get Started")
        pressA("Next")
        pressA("Next")
        pressA("Back")
        assertFocused("Next")
        pressA("Back")
        assertFocused("Next")
        pressA("Back")
        assertFocused("Get Started")
    }
}
