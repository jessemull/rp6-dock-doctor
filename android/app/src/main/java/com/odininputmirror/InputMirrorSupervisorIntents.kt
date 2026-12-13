package com.odininputmirror

import android.content.Context
import android.content.Intent

object InputMirrorSupervisorIntents {
    const val ACTION_FORCE_TV_PAD = "com.odininputmirror.action.FORCE_TV_PAD"
    const val ACTION_FORCE_HANDHELD = "com.odininputmirror.action.FORCE_HANDHELD"
    const val ACTION_TOGGLE_MODE = "com.odininputmirror.action.TOGGLE_MODE"

    fun supervisorIntent(context: Context, action: String): Intent =
        Intent(context, InputMirrorSupervisorService::class.java).setAction(action)
}