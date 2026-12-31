package com.odininputmirror.ui.profile

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.RoleTarget
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The words in the change sheet's cells, which screen readers skip for each choice's full name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShortNamesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun eachChoiceHasItsShortName() {
        val expected =
            mapOf(
                RoleTarget(GamepadRole.A) to "A",
                RoleTarget(GamepadRole.LEFTSHOULDER) to "L1",
                RoleTarget(GamepadRole.RIGHTTRIGGER) to "R2",
                RoleTarget(GamepadRole.DPUP) to "Up",
                RoleTarget(GamepadRole.LEFTX, -1) to "Left",
                RoleTarget(GamepadRole.RIGHTY, 1) to "Down",
                RoleTarget(GamepadRole.LEFTSTICK) to "L3",
                RoleTarget(GamepadRole.BACK) to "Select",
                RoleTarget(GamepadRole.START) to "Start",
                RoleTarget(GamepadRole.SYSTEM_HOME) to "Home",
                RoleTarget(GamepadRole.SYSTEM_BACK) to "Back",
            )
        val shown = mutableMapOf<RoleTarget, String>()
        compose.setContent { expected.keys.forEach { shown[it] = shortName(it).second } }
        compose.waitForIdle()
        assertEquals(expected, shown)
    }
}
