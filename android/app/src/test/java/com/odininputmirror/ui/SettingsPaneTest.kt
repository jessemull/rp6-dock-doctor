package com.odininputmirror.ui

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.odininputmirror.data.AndroidMirrorSettingsRepository
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.usecase.UndoSystemChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsPaneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun fields(view: View): List<EditText> =
        when (view) {
            is EditText -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
            else -> emptyList()
        }

    // Already at the limit, so nothing is saved and only the row itself can put the number back.
    @Test
    fun bothDockDelayFieldsStopAtTheLimit() {
        val viewModel =
            SettingsViewModel(
                appContext = compose.activity,
                deps =
                    SettingsDependencies(
                        settingsRepository = AndroidMirrorSettingsRepository(compose.activity),
                        buildReport = { "" },
                        clearLogs = {},
                        wakeSupervisor = {},
                        resetProduct = { PrivilegedResult.Ok(Unit) },
                        turnOff = { UndoSystemChanges.Report(emptyList()) },
                        backup = NoBackup,
                        loadInstalledApps = { emptyList() },
                        loadDockPad = {
                            DockPadSettingsUiState(
                                masterEnabled = true,
                                connectDebounceMs = 5_000,
                                disconnectDebounceMs = 5_000,
                            )
                        },
                        diagnosticsCacheDir = compose.activity.cacheDir,
                    ),
            )
        compose.setContent {
            CompositionLocalProvider(LocalGamepadBridge provides GamepadBridge()) {
                SettingsPane(MirrorUiState(), viewModel, onSelectBuiltIn = {})
            }
        }
        compose.waitUntil { fields(compose.activity.window.decorView).any { it.text.toString() == "5000" } }
        repeat(2) { index ->
            compose.runOnIdle {
                val edit = fields(compose.activity.window.decorView)[index]
                edit.isFocusableInTouchMode = true
                assertTrue(edit.requestFocus())
                edit.setText("9999")
            }
            compose.runOnIdle {
                fields(compose.activity.window.decorView)[index].onEditorAction(EditorInfo.IME_ACTION_DONE)
            }
            compose.runOnIdle {
                assertEquals("5000", fields(compose.activity.window.decorView)[index].text.toString())
            }
        }
    }
}
