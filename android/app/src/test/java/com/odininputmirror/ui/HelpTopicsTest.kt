package com.odininputmirror.ui

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.odininputmirror.BuildConfig
import com.odininputmirror.R
import com.odininputmirror.ui.theme.DockDoctorTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every help topic opens from the list, shows its own text, and goes back to the list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-xhdpi")
class HelpTopicsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun text(
        @StringRes id: Int,
    ) = compose.activity.getString(id)

    private fun show() {
        compose.setContent { DockDoctorTheme { HelpPane() } }
    }

    private fun open(
        @StringRes label: Int,
    ) {
        compose.onNodeWithText(text(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun assertShown(
        value: String,
        substring: Boolean = true,
    ) = assertTrue(
        "Not shown: $value",
        compose.onAllNodesWithText(value, substring = substring).fetchSemanticsNodes().isNotEmpty(),
    )

    // A blank line in the copy is a paragraph break, and a progress state loses its ellipsis.
    private fun topicShows(
        @StringRes label: Int,
        vararg ids: Int,
    ) {
        show()
        open(label)
        compose.onNodeWithContentDescription(text(R.string.help_back)).assertExists()
        ids.forEach { id ->
            // A label this short is found inside other copy, so only its own text counts.
            val substring = id !in SHORT_LABELS
            text(id).split("\n\n").forEach { assertShown(it.removeSuffix("…"), substring) }
        }
    }

    @Test
    fun whatTheAppIsTopicShowsItsText() =
        topicShows(
            R.string.help_what_this_app_is,
            R.string.help_start_rp6_dock_doctor_lets_a,
            R.string.help_start_the_app_exists_because_a,
            R.string.help_start_controllers_2_3_and_4_intro,
            R.string.help_start_rp6_dock_doctor_is_a,
        )

    @Test
    fun initialSetupTopicShowsItsText() =
        topicShows(
            R.string.help_first_session,
            R.string.help_start_do_these_steps_once_after,
            R.string.help_start_pair_each_pad_in_the,
            R.string.help_start_open_controllers_and_assign_controller,
            R.string.help_start_allow_the_status_notification_when,
            R.string.help_start_dock_the_handheld_to_the,
            R.string.help_start_confirm_that_dock_status_shows,
            R.string.help_start_you_can_reopen_the_guided,
        )

    @Test
    fun howForwardingWorksTopicShowsItsText() =
        topicShows(
            R.string.help_how_forwarding_works,
            R.string.help_start_automatic_forwarding_starts_when_a,
            R.string.help_start_map_each_emulator_once_to,
            R.string.help_start_controllers_2_3_and_4,
            R.string.help_start_while_forwarding_is_running_the,
            R.string.help_start_tv_controller_mode_chooses_the,
            R.string.help_start_if_every_assigned_pad_disconnects,
        )

    @Test
    fun theDockTabTopicShowsItsText() =
        topicShows(
            R.string.help_dock_settings,
            R.string.help_overview,
            R.string.help_settings_these_live_on_the_dock,
            R.string.dock_rp6_dock_doctor_setup,
            R.string.help_settings_opens_the_guided_setup_use,
            R.string.dock_status_heading,
            R.string.help_settings_display_shows_docked_or_undocked,
            R.string.dock_display,
            R.string.dock_docked,
            R.string.help_status_docked,
            R.string.dock_undocked,
            R.string.help_status_undocked,
            R.string.dock_forwarding,
            R.string.dock_on,
            R.string.help_status_forwarding_on,
            R.string.dock_starting,
            R.string.help_status_starting,
            R.string.dock_scanning,
            R.string.help_status_scanning,
            R.string.dock_standby,
            R.string.help_status_standby,
            R.string.dock_off,
            R.string.help_status_forwarding_off,
            R.string.dock_off,
            R.string.help_status_forwarding_retroid,
            R.string.dock_controller,
            R.string.dock_controller_connected,
            R.string.help_status_controller_connected,
            R.string.dock_connecting,
            R.string.help_status_connecting,
            R.string.dock_no_external_controller_detected,
            R.string.help_status_no_external,
            R.string.dock_no_built_in_controller_detected,
            R.string.help_status_no_built_in,
            R.string.dock_enable_rp6_dock_doctor,
            R.string.help_settings_turns_the_whole_app_on,
            R.string.dock_use_retroid_controls_when_docked,
            R.string.help_settings_when_this_is_on_docking,
        )

    @Test
    fun gesturesTopicShowsItsText() =
        topicShows(
            R.string.app_rail_gestures,
            R.string.help_overview,
            R.string.help_settings_these_shortcuts_work_on_the,
            R.string.gestures_home_as_back,
            R.string.help_settings_a_short_home_press_on,
            R.string.gestures_select_l1_back,
            R.string.help_settings_hold_select_and_l1_for,
            R.string.gestures_select_r1_home,
            R.string.help_settings_hold_select_and_r1_for,
            R.string.gestures_virtual_mouse,
            R.string.help_settings_l3_r3_turns_cursor_mode,
        )

    @Test
    fun controllersTopicShowsItsText() =
        topicShows(
            R.string.app_rail_controllers,
            R.string.help_overview,
            R.string.help_settings_these_live_on_the_controllers,
            R.string.help_settings_connect_controllers,
            R.string.help_settings_opens_system_bluetooth_settings_pair,
            R.string.help_settings_controller_1,
            R.string.help_settings_this_pad_becomes_player_1,
            R.string.help_settings_controllers_2_3_and_4,
            R.string.help_settings_each_filled_slot_becomes_a,
            R.string.controllers_map_buttons_title,
            R.string.help_settings_opens_mapping_for_the_assigned,
            R.string.help_settings_empty_slots,
            R.string.help_settings_clearing_every_slot_returns_the,
        )

    @Test
    fun extrasTopicShowsItsText() =
        topicShows(
            R.string.app_rail_extras,
            R.string.help_overview,
            R.string.help_settings_these_live_on_the_extras,
            R.string.extras_enable_extras,
            R.string.help_settings_turns_the_extras_below_on,
            R.string.extras_landscape_mode,
            R.string.help_settings_locks_the_display_to_landscape,
            R.string.extras_match_handheld,
            R.string.help_settings_extras_match_handheld,
            R.string.extras_performance,
            R.string.help_settings_extras_performance,
            R.string.extras_fan,
            R.string.help_settings_extras_fan,
            R.string.extras_refresh_rate,
            R.string.help_settings_extras_refresh_rate,
            R.string.extras_charge_separation,
            R.string.help_settings_extras_charge_separation,
            R.string.extras_stick_lights,
            R.string.extras_stick_lights_description,
            R.string.extras_vibration,
            R.string.help_settings_extras_vibration,
            R.string.extras_do_not_disturb,
            R.string.help_settings_extras_do_not_disturb,
            R.string.help_settings_extras_screen_off,
            R.string.help_settings_extras_screen_off_text,
        )

    @Test
    fun autoCloseTopicShowsItsText() =
        topicShows(
            R.string.app_rail_emulators,
            R.string.help_overview,
            R.string.help_settings_these_live_on_the_emulators,
            R.string.help_settings_turn_on_an_emulator_if,
        )

    @Test
    fun settingsTopicShowsItsText() =
        topicShows(
            R.string.app_rail_settings,
            R.string.help_overview,
            R.string.help_settings_these_live_on_the_settings,
            R.string.settings_status_notification,
            R.string.help_settings_allows_the_status_notification_the,
            R.string.help_settings_on_connect,
            R.string.help_settings_milliseconds_to_wait_after_the,
            R.string.help_settings_on_disconnect,
            R.string.help_settings_disconnect_debounce,
            R.string.extras_gamepad_takeover,
            R.string.help_settings_lets_the_docked_tv_path,
            R.string.settings_built_in_controller,
            R.string.help_settings_chooses_which_controller_is_the,
            R.string.settings_share_diagnostics,
            R.string.help_settings_packages_a_report_you_can,
            R.string.settings_save_diagnostics,
            R.string.help_settings_saves_that_same_report_under,
            R.string.settings_clear_logs,
            R.string.help_settings_empties_the_log_clear_it,
            R.string.settings_reset_rp6_dock_doctor,
            R.string.help_settings_runs_restore_stock_then_returns,
        )

    @Test
    fun commonTasksTopicShowsItsText() =
        topicShows(
            R.string.help_common_tasks,
            R.string.help_use_play_docked_with_one_pad,
            R.string.help_use_assign_controller_1_turn_on,
            R.string.help_use_set_up_local_multiplayer,
            R.string.help_use_assign_controllers_2_3_and,
            R.string.help_use_go_home,
            R.string.help_use_select_r1_home_how,
            R.string.help_use_use_the_handheld_buttons_on,
            R.string.help_use_turn_off_tv_controller_mode,
            R.string.help_use_fix_a_pad_whose_buttons,
            R.string.help_use_assign_the_pad_open_settings,
            R.string.help_use_reopen_setup,
            R.string.help_use_open_dock_and_choose_setup,
            R.string.help_use_collect_a_report,
            R.string.help_use_reproduce_the_problem_open_settings,
        )

    @Test
    fun troubleshootingTopicShowsItsText() =
        topicShows(
            R.string.help_if_something_is_wrong,
            R.string.help_use_the_tv_stays_black,
            R.string.help_use_check_the_dock_cable_and,
            R.string.help_use_forwarding_stays_on_standby,
            R.string.help_use_read_the_dock_status_line,
            R.string.help_use_the_pad_does_nothing_in,
            R.string.help_use_confirm_forwarding_is_on_and,
            R.string.help_use_both_players_move_as_player,
            R.string.help_use_assign_each_pad_to_its,
            R.string.help_use_dock_pads_do_not_show_up,
            R.string.help_use_choose_and_turn_on_the_pad,
            R.string.help_use_two_controllers_have_the_same,
            R.string.help_use_each_gets_a_short_tag,
            R.string.help_use_the_emulator_still_sees_the,
            R.string.help_use_forwarding_hides_that_pad_from,
            R.string.help_use_rumble_stays_on_the_handheld,
            R.string.help_use_that_is_the_current_rp6,
            R.string.help_use_select_r1_does_nothing,
            R.string.help_use_select_r1_home_hold,
            R.string.help_use_reset_left_the_wizard_closed,
            R.string.help_use_that_is_expected_reset_stays,
        )

    @Test
    fun resetAndUninstallTopicShowsItsText() =
        topicShows(
            R.string.help_recovery_and_uninstall,
            R.string.help_use_before_you_uninstall,
            R.string.help_use_run_restore_stock_in_settings,
            R.string.help_use_force_stop,
            R.string.help_use_force_stop_closes_the_app,
            R.string.help_use_go_back_to_an_older,
            R.string.help_use_android_will_not_install_an,
            R.string.help_use_if_the_app_will_not,
            R.string.help_use_reboot_that_stops_forwarding_and,
        )

    @Test
    fun supportTopicShowsItsText() =
        topicShows(
            R.string.help_about_and_support,
            R.string.help_use_rp6_dock_doctor_is_free,
            R.string.help_use_if_something_breaks_clear_the,
        )

    @Test
    fun supportShowsTheInstalledVersion() {
        show()
        open(R.string.help_about_and_support)
        assertShown(compose.activity.getString(R.string.help_use_version, BuildConfig.VERSION_NAME))
    }

    @Test
    fun initialSetupNumbersItsSteps() {
        show()
        open(R.string.help_first_session)
        listOf(
            R.string.help_start_pair_each_pad_in_the,
            R.string.help_start_open_controllers_and_assign_controller,
            R.string.help_start_allow_the_status_notification_when,
            R.string.help_start_dock_the_handheld_to_the,
            R.string.help_start_confirm_that_dock_status_shows,
        ).forEachIndexed { index, id -> assertShown("${index + 1}. ${text(id)}") }
    }

    @Test
    fun theBackArrowReturnsToTheListOnTheTopicThatWasOpen() {
        show()
        open(R.string.app_rail_extras)

        compose.onNodeWithContentDescription(text(R.string.help_back)).performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription(text(R.string.help_back)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.app_rail_extras)).assertIsFocused()
    }

    @Test
    fun systemBackReturnsToTheList() {
        show()
        open(R.string.help_common_tasks)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.help_what_this_app_is)).assertExists()
    }

    private companion object {
        val SHORT_LABELS =
            setOf(
                R.string.dock_on,
                R.string.dock_off,
                R.string.dock_docked,
                R.string.extras_match_handheld,
                R.string.extras_performance,
                R.string.extras_fan,
                R.string.extras_refresh_rate,
                R.string.extras_do_not_disturb,
            )
    }
}
