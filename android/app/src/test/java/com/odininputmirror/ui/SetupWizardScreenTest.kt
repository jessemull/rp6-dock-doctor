package com.odininputmirror.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.theme.DockDoctorTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class SetupWizardScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Application = RuntimeEnvironment.getApplication()
    private var covered by mutableStateOf(false)
    private val calls = mutableListOf<String>()

    private fun show(service: PrivilegedServiceStatus = PrivilegedServiceStatus.Available) {
        val controllers = ControllersViewModel(context, InputMirrorGraph(context, false), Dispatchers.Unconfined)
        compose.setContent {
            DockDoctorTheme {
                SetupWizardScreen(
                    returningUser = false,
                    mirror = MirrorUiState(serviceStatus = service),
                    onDockController = {},
                    onHomeAsBack = {},
                    onComboKill = {},
                    onVirtualMouse = {},
                    controllersViewModel = controllers,
                    onMapButtons = {},
                    covered = covered,
                    onFinished = { calls += "finished" },
                    onSkip = { calls += "skip" },
                )
            }
        }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun setupDoesNotGoPastWelcomeWithoutTheService() {
        show(PrivilegedServiceStatus.Unresponsive)
        compose.onNodeWithText("Get Started").assertDoesNotExist()
    }

    @Test
    fun focusCannotEnterSetupWhileMappingCoversIt() {
        covered = true
        show()
        compose.onNodeWithText("Get Started").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithText("Get Started").assertIsNotFocused()
        covered = false
        compose.waitForIdle()
        compose.onNodeWithText("Get Started").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithText("Get Started").assertIsFocused()
    }

    @Test
    fun theStepsLeadToDone() {
        show()
        tap("Get Started")
        tap("Next")
        tap("Next")
        tap("Done")
        assertEquals(listOf("finished"), calls)
    }

    @Test
    fun backStepsBackAndThenAsksBeforeLeaving() {
        show()
        tap("Get Started")
        back()
        compose.onNodeWithText("Get Started").assertExists()
        back()
        compose.onNodeWithText("Leave Setup?").assertExists()
        tap("Leave")
        assertEquals(listOf("skip"), calls)
    }

    @Test
    fun backIsLeftToWhateverCoversSetup() {
        show()
        tap("Get Started")
        covered = true
        compose.waitForIdle()
        compose.activityRule.scenario.onActivity {
            assertEquals(false, it.onBackPressedDispatcher.hasEnabledCallbacks())
        }
    }
}
