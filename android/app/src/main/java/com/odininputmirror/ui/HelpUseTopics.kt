package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.BuildConfig
import com.odininputmirror.R

@Composable
internal fun RecoveryTopic() {
    HelpSetting(
        stringResource(R.string.help_use_before_you_uninstall),
        stringResource(R.string.help_use_run_restore_stock_in_settings),
    )
    HelpSetting(
        stringResource(R.string.help_use_force_stop),
        stringResource(R.string.help_use_force_stop_closes_the_app),
    )
    HelpSetting(
        stringResource(R.string.help_use_go_back_to_an_older),
        stringResource(R.string.help_use_android_will_not_install_an),
    )
    HelpSetting(
        stringResource(R.string.help_use_if_the_app_will_not),
        stringResource(R.string.help_use_reboot_that_stops_forwarding_and),
    )
}

@Composable
internal fun TasksTopic() {
    HelpSetting(
        stringResource(R.string.help_use_play_docked_with_one_pad),
        stringResource(R.string.help_use_assign_controller_1_turn_on),
    )
    HelpSetting(
        stringResource(R.string.help_use_set_up_local_multiplayer),
        stringResource(R.string.help_use_assign_controllers_2_3_and),
    )
    HelpSetting(
        stringResource(R.string.help_use_leave_a_game),
        stringResource(R.string.help_use_turn_on_select_start_exit),
    )
    HelpSetting(
        stringResource(R.string.help_use_use_the_handheld_buttons_on),
        stringResource(R.string.help_use_turn_off_tv_controller_mode),
    )
    HelpSetting(
        stringResource(R.string.help_use_fix_a_pad_whose_buttons),
        stringResource(R.string.help_use_assign_the_pad_open_settings),
    )
    HelpSetting(
        stringResource(R.string.help_use_reopen_setup),
        stringResource(R.string.help_use_open_dock_and_choose_setup),
    )
    HelpSetting(
        stringResource(R.string.help_use_collect_a_report),
        stringResource(R.string.help_use_reproduce_the_problem_open_settings),
    )
}

@Composable
internal fun ProblemsTopic() {
    HelpBody(stringResource(R.string.help_use_start_from_what_you_see))
    HelpSetting(
        stringResource(R.string.help_use_the_tv_stays_black),
        stringResource(R.string.help_use_check_the_dock_cable_and),
    )
    HelpSetting(
        stringResource(R.string.help_use_forwarding_stays_on_standby),
        stringResource(R.string.help_use_read_the_dock_status_line),
    )
    HelpSetting(
        stringResource(R.string.help_use_the_pad_does_nothing_in),
        stringResource(R.string.help_use_confirm_forwarding_is_on_and),
    )
    HelpSetting(
        stringResource(R.string.help_use_both_players_move_as_player),
        stringResource(R.string.help_use_assign_each_pad_to_its),
    )
    HelpSetting(
        stringResource(R.string.help_use_dock_pads_do_not_show_up),
        stringResource(R.string.help_use_players_2_to_4_need_controller_1),
    )
    HelpSetting(
        stringResource(R.string.help_use_two_controllers_have_the_same),
        stringResource(R.string.help_use_each_gets_a_short_tag),
    )
    HelpSetting(
        stringResource(R.string.help_use_the_emulator_still_sees_the),
        stringResource(R.string.help_use_forwarding_hides_that_pad_from),
    )
    HelpSetting(
        stringResource(R.string.help_use_rumble_stays_on_the_handheld),
        stringResource(R.string.help_use_that_is_the_current_rp6),
    )
    HelpSetting(
        stringResource(R.string.help_use_select_start_does_nothing),
        stringResource(R.string.help_use_select_start_exit_hold),
    )
    HelpSetting(
        stringResource(R.string.help_use_reset_left_the_wizard_closed),
        stringResource(R.string.help_use_that_is_expected_reset_stays),
    )
}

@Composable
internal fun SupportTopic() {
    HelpBody(stringResource(R.string.help_use_version, BuildConfig.VERSION_NAME))
    HelpBody(
        stringResource(R.string.help_use_rp6_dock_doctor_is_free),
    )
    HelpBody(
        stringResource(R.string.help_use_if_something_breaks_clear_the),
    )
}
