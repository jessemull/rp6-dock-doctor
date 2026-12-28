package com.odininputmirror

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import com.odininputmirror.domain.model.DockController

private const val SESSION_CHOICE_REQUEST_CODE = 1

/**
 * The service's ongoing notification. During a dock session, [playing] adds the action that switches
 * this dock to the other controller.
 */
internal fun statusNotification(
    context: Context,
    text: String,
    playing: DockController?,
): Notification {
    val builder =
        Notification
            .Builder(context, InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_mirror)
            .setOngoing(true)
            .setContentIntent(openAppIntent(context))
    if (playing != null) {
        val next = playing.other
        builder.addAction(
            Notification.Action
                .Builder(
                    null,
                    context.getString(
                        if (next == DockController.BuiltIn) {
                            R.string.notif_action_switch_to_built_in
                        } else {
                            R.string.notif_action_switch_to_external
                        },
                    ),
                    PendingIntent.getService(
                        context,
                        SESSION_CHOICE_REQUEST_CODE,
                        InputMirrorSupervisorIntents.sessionChoiceIntent(context, next),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ).build(),
        )
    }
    return builder.build()
}
