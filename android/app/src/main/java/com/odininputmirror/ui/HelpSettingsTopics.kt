package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun DockSettingsTopic() {
    HelpBody(stringResource(R.string.help_settings_these_live_on_the_dock))
    HelpSetting(
        stringResource(R.string.dock_rp6_dock_doctor_setup),
        stringResource(R.string.help_settings_opens_the_guided_setup_use),
    )
    HelpSetting(
        stringResource(R.string.dock_dock_status),
        stringResource(R.string.help_settings_display_shows_docked_or_undocked),
    )
    HelpSetting(
        stringResource(R.string.dock_enable_rp6_dock_doctor),
        stringResource(R.string.help_settings_turns_the_whole_app_on),
    )
    HelpSetting(
        stringResource(R.string.dock_automatic_forwarding),
        stringResource(R.string.help_settings_when_this_is_on_docking),
    )
    HelpSetting(
        stringResource(R.string.dock_tv_controller_mode),
        stringResource(R.string.help_settings_on_uses_the_external_pad),
    )
}

@Composable
internal fun ControllersTopic() {
    HelpBody(stringResource(R.string.help_settings_these_live_on_the_controllers))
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
        stringResource(R.string.help_settings_empty_slots),
        stringResource(R.string.help_settings_clearing_every_slot_returns_the),
    )
}

@Composable
internal fun GesturesTopic() {
    HelpBody(stringResource(R.string.help_settings_these_shortcuts_work_on_the))
    HelpSetting(
        stringResource(R.string.gestures_home_as_back),
        stringResource(R.string.help_settings_a_short_home_press_on),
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
    HelpBody(
        stringResource(R.string.help_settings_these_live_on_the_extras),
    )
    HelpSetting(
        stringResource(R.string.extras_enable_extras),
        stringResource(R.string.help_settings_turns_the_extras_below_on),
    )
    HelpSetting(
        stringResource(R.string.extras_gamepad_takeover),
        stringResource(R.string.help_settings_lets_the_docked_tv_path),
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
    HelpBody(stringResource(R.string.help_settings_these_live_on_the_emulators))
    HelpBody(
        stringResource(R.string.help_settings_turn_on_an_emulator_if),
    )
    HelpSetting(
        stringResource(R.string.help_settings_on_connect),
        stringResource(R.string.help_settings_milliseconds_to_wait_after_the),
    )
    HelpSetting(
        stringResource(R.string.help_settings_on_disconnect),
        stringResource(R.string.help_settings_disconnect_debounce),
    )
}

@Composable
internal fun SettingsTopic() {
    HelpBody(stringResource(R.string.help_settings_these_live_on_the_settings))
    HelpSetting(
        stringResource(R.string.settings_map_controls),
        stringResource(R.string.help_settings_opens_mapping_for_the_assigned),
    )
    HelpSetting(
        stringResource(R.string.settings_built_in_controller),
        stringResource(R.string.help_settings_chooses_which_controller_is_the),
    )
    HelpSetting(
        stringResource(R.string.settings_forward_rumble),
        stringResource(R.string.help_settings_default_is_on_the_rp6),
    )
    HelpSetting(
        stringResource(R.string.settings_strength),
        stringResource(R.string.help_settings_sets_how_hard_a_test),
    )
    HelpSetting(
        stringResource(R.string.settings_test_rumble),
        stringResource(R.string.help_settings_sends_a_short_rumble_command),
    )
    HelpSetting(
        stringResource(R.string.settings_status_notification),
        stringResource(R.string.help_settings_allows_the_status_notification_the),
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
        stringResource(R.string.settings_restore_stock),
        stringResource(R.string.help_settings_turns_rp6_dock_doctor_off),
    )
    HelpSetting(
        stringResource(R.string.settings_reset_rp6_dock_doctor),
        stringResource(R.string.help_settings_runs_restore_stock_then_returns),
    )
}
