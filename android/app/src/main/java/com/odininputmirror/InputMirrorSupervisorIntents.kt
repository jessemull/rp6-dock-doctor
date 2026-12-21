package com.odininputmirror

import android.content.Context
import android.content.Intent
import com.odininputmirror.domain.model.DockController

object InputMirrorSupervisorIntents {
    /** Play this dock with [EXTRA_CHOICE]; ignored outside a dock session. */
    const val ACTION_SET_SESSION_CHOICE = "com.odininputmirror.action.SET_SESSION_CHOICE"
    const val EXTRA_CHOICE = "choice"

    fun supervisorIntent(
        context: Context,
        action: String,
    ): Intent = Intent(context, InputMirrorSupervisorService::class.java).setAction(action)

    fun sessionChoiceIntent(
        context: Context,
        choice: DockController,
    ): Intent = supervisorIntent(context, ACTION_SET_SESSION_CHOICE).putExtra(EXTRA_CHOICE, choice.name)

    fun sessionChoiceOf(intent: Intent): DockController? =
        intent.getStringExtra(EXTRA_CHOICE)?.let { name -> DockController.values().firstOrNull { it.name == name } }
}
