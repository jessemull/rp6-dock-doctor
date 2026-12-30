package com.odininputmirror

import android.content.Context
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.data.pack.PackFault
import com.odininputmirror.data.pack.PackIssue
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
        is PackProblem.PacksNotLoaded ->
            context.getString(R.string.pack_problem_not_loaded_title) to
                problems.joinToString("\n") { it.text(context) }
    }

internal fun PackIssue.text(context: Context): String =
    when (this) {
        is PackIssue.ActionsRejected ->
            context.getString(R.string.pack_issue_actions_rejected, path, fault.text(context))
        is PackIssue.Rejected -> context.getString(R.string.pack_issue_rejected, path, fault.text(context))
        is PackIssue.ModelNamedTwice ->
            context.getString(R.string.pack_issue_model_named_twice, model, ids.joinToString())
        is PackIssue.NoDevicePack -> context.getString(R.string.pack_issue_no_device_pack, model)
    }

private fun PackFault.text(context: Context): String =
    when (this) {
        is PackFault.NoVersion -> context.getString(R.string.pack_fault_no_version, readsVersion)
        is PackFault.WrongVersion -> context.getString(R.string.pack_fault_wrong_version, version, readsVersion)
        PackFault.NoModels -> context.getString(R.string.pack_fault_no_models)
        is PackFault.ExtraNeedsUnlistedProp -> context.getString(R.string.pack_fault_unlisted_prop, extraId)
        PackFault.BlankPermit -> context.getString(R.string.pack_fault_blank_permit)
        PackFault.NoHookType -> context.getString(R.string.pack_fault_no_hook_type)
        PackFault.BlankInList -> context.getString(R.string.pack_fault_blank_in_list)
        is PackFault.HookMissing -> context.getString(R.string.pack_fault_hook_missing, type, field)
        // The JSON parser's own words.
        is PackFault.Unreadable -> message.toString()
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
