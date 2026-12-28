package com.odininputmirror.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.odininputmirror.domain.repository.DockStateRepository

internal class AndroidDisplayDockStateRepository(
    context: Context,
    private val forceDockMode: Boolean = false,
) : DockStateRepository {
    private val displayManager = context.applicationContext.getSystemService(DisplayManager::class.java)

    override fun isDockActive(): Boolean {
        if (forceDockMode) {
            return true
        }

        return displayManager.displays.any { isExternalDisplayOn(it.displayId, it.state) }
    }
}

/** True for a display that is not the handheld's own screen and is not switched off. */
internal fun isExternalDisplayOn(
    displayId: Int,
    state: Int,
): Boolean = displayId != Display.DEFAULT_DISPLAY && state != Display.STATE_OFF
