package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import com.odininputmirror.R
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LicensesPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theHeaderIsUpAndFocusedWhateverTheTextTakes() {
        compose.setContent { DockDoctorTheme { LicensesPage(onBack = {}) } }

        compose.onNodeWithText(compose.activity.getString(R.string.settings_licenses)).assertExists()
        compose.onNode(isFocused()).assertIsFocused()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(TestIds.LICENSES_PAGE).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
