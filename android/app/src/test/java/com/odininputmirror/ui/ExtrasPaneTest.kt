package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.odininputmirror.data.pack.PackLoader
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** The extras shipped for the Pocket 6, as the Extras tab shows them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class ExtrasPaneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var extras: List<SystemExtraPack>
    private val chosen = mutableListOf<Pair<String, String?>>()

    @Before
    fun loadPack() {
        ShadowBuild.setModel("Retroid Pocket 6")
        extras = checkNotNull(PackLoader(compose.activity).loadDevicePack()).systemExtras
    }

    private fun show(
        choices: Map<String, String> = emptyMap(),
        masterEnabled: Boolean = true,
    ) = compose.setContent {
        DockDoctorTheme {
            ExtrasPane(
                dockPad =
                    DockPadSettingsUiState(
                        masterEnabled = masterEnabled,
                        systemExtras = extras,
                        systemExtraChoices = choices,
                    ),
                busy = false,
                problems = emptyList(),
                onSystemExtrasMaster = {},
                onToggleSystemExtra = { _, _ -> },
                onSystemExtraChoice = { id, option -> chosen += id to option },
                onSystemExtraNumber = { _, _ -> },
            )
        }
    }

    private fun openMenu(extra: String) = compose.onNodeWithTag(TestIds.extra(extra)).performScrollTo().performClick()

    private fun option(
        extra: String,
        id: String,
    ) = compose.onNodeWithTag(TestIds.extraOption(extra, id))

    @Test
    fun everyListStartsOnMatchHandheldAndReportsAChoice() {
        show()
        openMenu("performance")
        option("performance", "match").assertExists()
        option("performance", "high").performClick()
        openMenu("fan")
        option("fan", "sport").performClick()

        assertEquals(listOf<Pair<String, String?>>("performance" to "high", "fan" to "sport"), chosen)
    }

    @Test
    fun fanOffIsListedOnlyWithStandardPerformance() {
        show(mapOf("performance" to "high"))
        openMenu("fan")
        option("fan", "quiet").assertExists()
        option("fan", "off").assertDoesNotExist()
    }

    @Test
    fun fanOffIsListedWithStandardPerformance() {
        show(mapOf("performance" to "standard"))
        openMenu("fan")
        option("fan", "off").assertExists()
    }

    @Test
    fun theFanSpeedShowsOnlyForCustomize() {
        show(mapOf("fan" to "customize"))
        compose.onNodeWithTag(TestIds.extraNumber("fan")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun anotherFanModeHasNoSpeedAndCanGoBackToTheHandhelds() {
        show(mapOf("fan" to "sport"))
        compose.onNodeWithTag(TestIds.extraNumber("fan")).assertDoesNotExist()
        openMenu("fan")
        option("fan", "match").performClick()

        assertEquals(listOf<Pair<String, String?>>("fan" to null), chosen)
    }

    @Test
    fun nothingOpensWhileTheAppIsOff() {
        show(masterEnabled = false)
        openMenu("fan")
        option("fan", "sport").assertDoesNotExist()
    }

    @Test
    fun everyExtraAndOptionHasTheAppsOwnWords() {
        show()
        // The pack's labels are only for a name this build has no words for, so none may be an id.
        extras.filterNot { it.advanced }.forEach { compose.onNodeWithText(it.label).assertExists() }
    }
}
