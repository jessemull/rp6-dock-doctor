package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun DockSettingsTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_live_on_the_dock),
        divider = false,
    )
    HelpSetting(
        stringResource(R.string.dock_rp6_dock_doctor_setup),
        stringResource(R.string.help_settings_opens_the_guided_setup_use),
    )
    HelpSetting(
        stringResource(R.string.dock_status_heading),
        stringResource(R.string.help_settings_display_shows_docked_or_undocked),
    )
    HelpBadgeGroup(
        stringResource(R.string.dock_display),
        listOf(
            HelpBadge(
                stringResource(R.string.dock_docked),
                StatusTone.Good,
                stringResource(R.string.help_status_docked),
            ),
            HelpBadge(
                stringResource(R.string.dock_undocked),
                StatusTone.Off,
                stringResource(R.string.help_status_undocked),
            ),
        ),
    )
    HelpBadgeGroup(
        stringResource(R.string.dock_forwarding),
        listOf(
            HelpBadge(
                stringResource(R.string.dock_on),
                StatusTone.Good,
                stringResource(R.string.help_status_forwarding_on),
            ),
            HelpBadge(
                stringResource(R.string.dock_starting),
                StatusTone.Busy,
                stringResource(R.string.help_status_starting),
            ),
            HelpBadge(
                stringResource(R.string.dock_scanning),
                StatusTone.Busy,
                stringResource(R.string.help_status_scanning),
            ),
            HelpBadge(
                stringResource(R.string.dock_standby),
                StatusTone.Off,
                stringResource(R.string.help_status_standby),
            ),
            HelpBadge(
                stringResource(R.string.dock_off),
                StatusTone.Bad,
                stringResource(R.string.help_status_forwarding_off),
            ),
            HelpBadge(
                stringResource(R.string.dock_off),
                StatusTone.Off,
                stringResource(R.string.help_status_forwarding_retroid),
            ),
        ),
    )
    HelpBadgeGroup(
        stringResource(R.string.dock_controller),
        listOf(
            HelpBadge(
                stringResource(R.string.dock_controller_connected),
                StatusTone.Good,
                stringResource(R.string.help_status_controller_connected),
            ),
            HelpBadge(
                stringResource(R.string.dock_connecting),
                StatusTone.Busy,
                stringResource(R.string.help_status_connecting),
            ),
            HelpBadge(
                stringResource(R.string.dock_no_external_controller_detected),
                StatusTone.Wait,
                stringResource(R.string.help_status_no_external),
            ),
            HelpBadge(
                stringResource(R.string.dock_no_built_in_controller_detected),
                StatusTone.Bad,
                stringResource(R.string.help_status_no_built_in),
            ),
        ),
    )
    HelpSetting(
        stringResource(R.string.dock_enable_rp6_dock_doctor),
        stringResource(R.string.help_settings_turns_the_whole_app_on),
    )
    HelpSetting(
        stringResource(R.string.dock_use_retroid_controls_when_docked),
        stringResource(R.string.help_settings_when_this_is_on_docking),
    )
}

@Composable
internal fun ControllersTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_live_on_the_controllers),
        divider = false,
    )
    HelpSetting(
        stringResource(R.string.help_settings_connect_controllers),
        stringResource(R.string.help_settings_opens_system_bluetooth_settings_pair),
    )
    HelpSetting(
        stringResource(R.string.help_settings_controller_1),
        stringResource(R.string.help_settings_this_pad_becomes_player_1),
    )
    HelpSetting(
        stringResource(R.string.help_settings_controllers_2_3_and_4),
        stringResource(R.string.help_settings_each_filled_slot_becomes_a),
    )
    HelpSetting(
        stringResource(R.string.controllers_map_buttons_title),
        stringResource(R.string.help_settings_opens_mapping_for_the_assigned),
    )
    HelpSetting(
        stringResource(R.string.help_settings_empty_slots),
        stringResource(R.string.help_settings_clearing_every_slot_returns_the),
    )
}

@Composable
internal fun GesturesTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_shortcuts_work_on_the),
        divider = false,
    )
    HelpSetting(
        stringResource(R.string.gestures_home_as_back),
        stringResource(R.string.help_settings_a_short_home_press_on),
    )
    HelpSetting(
        stringResource(R.string.gestures_select_l3_back),
        stringResource(R.string.help_settings_hold_select_and_l3_for),
    )
    HelpSetting(
        stringResource(R.string.gestures_select_start_exit),
        stringResource(R.string.help_settings_hold_select_and_start_for),
    )
    HelpSetting(
        stringResource(R.string.gestures_virtual_mouse),
        stringResource(R.string.help_settings_select_r3_turns_cursor_mode),
    )
}

@Composable
internal fun ExtrasTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_live_on_the_extras),
        divider = false,
    )
    HelpSetting(
        stringResource(R.string.extras_enable_extras),
        stringResource(R.string.help_settings_turns_the_extras_below_on),
    )
    HelpSetting(
        stringResource(R.string.extras_landscape_mode),
        stringResource(R.string.help_settings_locks_the_display_to_landscape),
    )
    HelpSetting(
        stringResource(R.string.extras_dim_screen),
        stringResource(R.string.help_settings_shortens_the_pocket_screen_timeout),
    )
    HelpSetting(
        stringResource(R.string.extras_performance_fan_mode),
        stringResource(R.string.help_settings_raises_the_fan_profile_while),
    )
}

@Composable
internal fun EmulatorsTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_live_on_the_emulators),
        divider = false,
    )
    HelpBody(
        stringResource(R.string.help_settings_turn_on_an_emulator_if),
    )
}

@Composable
internal fun SettingsTopic() {
    HelpSetting(
        stringResource(R.string.help_overview),
        stringResource(R.string.help_settings_these_live_on_the_settings),
        divider = false,
    )
    HelpSetting(
        stringResource(R.string.settings_status_notification),
        stringResource(R.string.help_settings_allows_the_status_notification_the),
    )
    HelpSetting(
        stringResource(R.string.help_settings_on_connect),
        stringResource(R.string.help_settings_milliseconds_to_wait_after_the),
    )
    HelpSetting(
        stringResource(R.string.help_settings_on_disconnect),
        stringResource(R.string.help_settings_disconnect_debounce),
    )
    HelpSetting(
        stringResource(R.string.extras_gamepad_takeover),
        stringResource(R.string.help_settings_lets_the_docked_tv_path),
    )
    HelpSetting(
        stringResource(R.string.settings_built_in_controller),
        stringResource(R.string.help_settings_chooses_which_controller_is_the),
    )
    HelpSetting(
        stringResource(R.string.settings_share_diagnostics),
        stringResource(R.string.help_settings_packages_a_report_you_can),
    )
    HelpSetting(
        stringResource(R.string.settings_save_diagnostics),
        stringResource(R.string.help_settings_saves_that_same_report_under),
    )
    HelpSetting(
        stringResource(R.string.settings_clear_logs),
        stringResource(R.string.help_settings_empties_the_log_clear_it),
    )
    HelpSetting(
        stringResource(R.string.settings_reset_rp6_dock_doctor),
        stringResource(R.string.help_settings_runs_restore_stock_then_returns),
    )
}
