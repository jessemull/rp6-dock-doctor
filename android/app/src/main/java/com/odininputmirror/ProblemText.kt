package com.odininputmirror

import android.content.Context
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.pack.HookAction

// The words for what the domain and data layers report as data.

internal fun RestoreStep.label(context: Context): String =
    context.getString(
        when (this) {
            RestoreStep.PrivilegedService -> R.string.restore_step_privileged_service
            RestoreStep.StopForwarding -> R.string.restore_step_stop_forwarding
            RestoreStep.HiddenControllers -> R.string.restore_step_hidden_controllers
            RestoreStep.DockExtras -> R.string.restore_step_dock_extras
            RestoreStep.Bluetooth -> R.string.restore_step_bluetooth
        },
    )

internal fun RestoreDetail.text(context: Context): String =
    when (this) {
        RestoreDetail.NoService -> context.getString(R.string.restore_detail_no_service)
        RestoreDetail.NoForwardingProcess -> context.getString(R.string.restore_detail_no_process)
        RestoreDetail.ForwardingStillRunning -> context.getString(R.string.restore_detail_still_running)
        RestoreDetail.ControllersBack -> context.getString(R.string.restore_detail_controllers_back)
        RestoreDetail.ControllersStillHidden -> context.getString(R.string.restore_detail_controllers_hidden)
        RestoreDetail.NoExtrasApplied -> context.getString(R.string.restore_detail_no_extras)
        RestoreDetail.ExtrasRestored -> context.getString(R.string.restore_detail_extras_restored)
        is RestoreDetail.ExtrasRemaining ->
            context.getString(R.string.restore_detail_extras_remaining, names.joinToString(", "))
        is RestoreDetail.ExtrasNotLoaded -> problem.text(context)
        RestoreDetail.BluetoothNothingPending -> context.getString(R.string.restore_detail_bluetooth_nothing)
        RestoreDetail.BluetoothEnabled -> context.getString(R.string.restore_detail_bluetooth_enabled)
        RestoreDetail.BluetoothStillOff -> context.getString(R.string.restore_detail_bluetooth_off)
        RestoreDetail.StepFailed -> context.getString(R.string.restore_detail_failed)
    }

internal fun BaselineProblem.text(context: Context): String =
    when (this) {
        is BaselineProblem.NewerVersion -> context.getString(R.string.pack_problem_baselines_newer, version)
        is BaselineProblem.Unreadable ->
            keptAs?.let { context.getString(R.string.pack_problem_baselines_unreadable_kept, it) }
                ?: context.getString(R.string.pack_problem_baselines_unreadable)
    }

/** The title and text of the notification for [this]. */
internal fun PackProblem.notice(context: Context): Pair<String, String> =
    when (this) {
        is PackProblem.SavedExtras ->
            context.getString(R.string.pack_problem_extras_title) to problem.text(context)
        PackProblem.NoPackForModel ->
            context.getString(R.string.pack_problem_no_pack_title) to
                context.getString(R.string.pack_problem_no_pack_text)
        PackProblem.RestoreFailed ->
            context.getString(R.string.pack_problem_extras_title) to
                context.getString(R.string.pack_problem_restore_failed)
        PackProblem.RestoreFailedWhileDocked ->
            context.getString(R.string.pack_problem_extras_title) to
                context.getString(R.string.pack_problem_restore_failed_docked)
        // Each issue is already in the app log and the hook log, which a device report includes.
        is PackProblem.PacksNotLoaded ->
            context.getString(R.string.app_name) to context.getString(R.string.pack_problem_not_loaded)
    }

// The keys a pack's notices may use, and the app's words for each.
private val PACK_WORDS =
    mapOf(
        "product_name" to R.string.pack_notice_title,
        "display_connected" to R.string.pack_notice_display_connected,
        "display_disconnected" to R.string.pack_notice_display_disconnected,
    )

/** The title and text of a pack's `notify` hook. A key this build lacks leaves the pack's own words. */
internal fun HookAction.notice(context: Context): Pair<String, String> {
    fun words(key: String?) = PACK_WORDS[key]?.let { context.getString(it) }
    return (words(titleKey) ?: title ?: context.getString(R.string.app_name)) to (words(textKey) ?: text.orEmpty())
}
