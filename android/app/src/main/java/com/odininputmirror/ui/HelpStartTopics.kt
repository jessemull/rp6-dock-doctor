package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun AboutAppTopic() {
    HelpBody(
        stringResource(R.string.help_start_rp6_dock_doctor_lets_a),
    )
    HelpBody(
        stringResource(R.string.help_start_the_app_exists_because_a),
    )
    HelpBody(
        stringResource(R.string.help_start_controllers_2_3_and_4_intro),
    )
    HelpBody(
        stringResource(R.string.help_start_rp6_dock_doctor_is_a),
    )
}

@Composable
internal fun FirstSessionTopic() {
    HelpBody(stringResource(R.string.help_start_do_these_steps_once_after))
    HelpStep(1, stringResource(R.string.help_start_pair_each_pad_in_the))
    HelpStep(2, stringResource(R.string.help_start_open_controllers_and_assign_controller))
    HelpStep(3, stringResource(R.string.help_start_allow_the_status_notification_when))
    HelpStep(4, stringResource(R.string.help_start_dock_the_handheld_to_the))
    HelpStep(5, stringResource(R.string.help_start_confirm_that_dock_status_shows))
    HelpBody(
        stringResource(R.string.help_start_you_can_reopen_the_guided),
    )
}

@Composable
internal fun ForwardingTopic() {
    HelpBody(
        stringResource(R.string.help_start_automatic_forwarding_starts_when_a),
    )
    HelpBody(
        stringResource(R.string.help_start_map_each_emulator_once_to),
    )
    HelpBody(
        stringResource(R.string.help_start_controllers_2_3_and_4),
    )
    HelpBody(
        stringResource(R.string.help_start_while_forwarding_is_running_the),
    )
    HelpBody(
        stringResource(R.string.help_start_tv_controller_mode_chooses_the),
    )
    HelpBody(
        stringResource(R.string.help_start_if_every_assigned_pad_disconnects),
    )
}
