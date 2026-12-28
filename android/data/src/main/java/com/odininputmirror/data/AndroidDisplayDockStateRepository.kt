package com.odininputmirror.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.odininputmirror.domain.repository.DockStateRepository

internal class AndroidDisplayDockStateRepository(
    context: Context,
    private val forceDockMode: Boolean = false,
) : DockStateRepository {
    private val displayManager = context.applicationContext.getSystemService(DisplayManager::class.java)
    private val powerManager = context.applicationContext.getSystemService(PowerManager::class.java)
    private val verdict = DockVerdict({ powerManager.isInteractive }, SystemClock::elapsedRealtime)

    override fun isDockActive(): Boolean {
        if (forceDockMode) {
            return true
        }

        val displays = displayManager.displays
        return verdict.read(
            lit = displays.any { isExternalDisplayOn(it.displayId, it.state) },
            attached = displays.any { it.displayId != Display.DEFAULT_DISPLAY },
        )
    }
}

/**
 * Turns display readings into the dock verdict. Sleeping darkens an attached display, which is not an
 * undock, so a dock that was showing stays one until the handheld has been awake for [WAKE_GRACE_MS]
 * with the display still dark. A display that goes away always undocks.
 */
internal class DockVerdict(
    private val isAwake: () -> Boolean,
    private val nowMs: () -> Long,
) {
    private var docked = false
    private var slept = false
    private var graceEndsMs: Long? = null

    @Synchronized
    fun read(
        lit: Boolean,
        attached: Boolean,
    ): Boolean {
        if (lit || !attached || !docked) {
            docked = lit
            slept = false
            graceEndsMs = null
        } else if (!isAwake()) {
            slept = true
            graceEndsMs = null
        } else if (slept) {
            val ends = graceEndsMs ?: (nowMs() + WAKE_GRACE_MS).also { graceEndsMs = it }
            docked = nowMs() < ends
        } else {
            docked = false
        }
        return docked
    }

    companion object {
        const val WAKE_GRACE_MS = 5_000L
    }
}

/** True for a display that is not the handheld's own screen and is not switched off. */
internal fun isExternalDisplayOn(
    displayId: Int,
    state: Int,
): Boolean = displayId != Display.DEFAULT_DISPLAY && state != Display.STATE_OFF
