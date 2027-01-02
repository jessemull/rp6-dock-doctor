package com.odininputmirror.ui

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.core.view.children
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
    private val numbers = mutableListOf<Pair<String, Int>>()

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
                onSystemExtraNumber = { id, number -> numbers += id to number },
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
        compose
            .onNodeWithTag(
                TestIds.part(TestIds.extraNumber("fan"), TestIds.FIELD),
            ).performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun anotherFanModeHasNoSpeedAndCanGoBackToTheHandhelds() {
        show(mapOf("fan" to "sport"))
        compose.onNodeWithTag(TestIds.part(TestIds.extraNumber("fan"), TestIds.FIELD)).assertDoesNotExist()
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
        // The pack's words are only for an id this build has no words for, so none of them may show.
        extras =
            extras.map { extra ->
                extra.copy(
                    label = PACK_WORDS,
                    description = PACK_WORDS,
                    options = extra.options.map { it.copy(label = PACK_WORDS) },
                )
            }
        show(mapOf("performance" to "standard"))
        compose.onAllNodesWithText(PACK_WORDS, substring = true).assertCountEquals(0)
        extras.filter { it.options.isNotEmpty() }.forEach { extra ->
            openMenu(extra.id)
            extra.options.forEach { option(extra.id, it.id).assertExists() }
            compose.onAllNodesWithText(PACK_WORDS, substring = true).assertCountEquals(0)
            option(extra.id, "match").performClick()
        }
    }

    @Test
    fun aListSaysWhichSettingItIsFor() {
        show()
        compose.onNodeWithTag(TestIds.extra("fan")).assertContentDescriptionContains("Fan", substring = true)
        compose
            .onNodeWithTag(
                TestIds.extra("performance"),
            ).assertContentDescriptionContains("Performance", substring = true)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theControllerStopsOnEveryRowBothWays() {
        show(mapOf("fan" to "customize"))
        val rows =
            extras.filterNot { it.advanced }.flatMap { extra ->
                listOfNotNull(
                    TestIds.extra(extra.id),
                    TestIds.part(TestIds.extraNumber("fan"), TestIds.FIELD).takeIf {
                        extra.id ==
                            "fan"
                    },
                )
            }
        compose.onNodeWithTag(TestIds.USE_EXTRAS).requestFocus()

        fun press(key: Key): String {
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.waitForIdle()
            return compose.onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.TestTag]
        }

        assertEquals(rows, rows.map { press(Key.DirectionDown) })
        assertEquals(rows.reversed().drop(1) + TestIds.USE_EXTRAS, rows.map { press(Key.DirectionUp) })
    }

    @Test
    fun aNewFanSpeedIsReported() {
        show(mapOf("fan" to "customize"))
        compose.onNodeWithTag(TestIds.part(TestIds.extraNumber("fan"), TestIds.FIELD)).performScrollTo().performClick()
        val field = checkNotNull(findEditText(compose.activity.window.decorView))
        compose.runOnUiThread {
            field.isFocusable = true
            field.isFocusableInTouchMode = true
            field.requestFocus()
            field.setText("70")
            field.onEditorAction(EditorInfo.IME_ACTION_DONE)
        }
        compose.waitForIdle()

        assertEquals(listOf("fan" to 70), numbers)
    }

    private fun findEditText(view: View): EditText? =
        view as? EditText ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::findEditText)

    private companion object {
        const val PACK_WORDS = "words from the pack"
    }
}
