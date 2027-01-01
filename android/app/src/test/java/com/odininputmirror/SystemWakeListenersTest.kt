package com.odininputmirror

import android.hardware.display.DisplayManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDisplayManager

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SystemWakeListenersTest {
    private var docked = false
    private var wakes = 0
    private var changes = 0
    private val readings = mutableListOf<Boolean>()

    private fun TestScope.listeners() =
        SystemWakeListeners(
            scope = this,
            isDockActive = { docked },
            onDockReading = { readings += it },
            displaySettleMs = { connecting -> if (connecting) CONNECT_MS else DISCONNECT_MS },
            onDeviceChanged = { changes++ },
            wake = { wakes++ },
        )

    @Test
    fun aDisplayWakesTheSupervisorOnceItsDelayIsUp() =
        runTest {
            val listeners = listeners()
            docked = true

            listeners.displayListener.onDisplayAdded(1)
            advanceTimeBy(CONNECT_MS)
            assertEquals(0, wakes)
            runCurrent()
            assertEquals(1, wakes)

            docked = false
            listeners.displayListener.onDisplayRemoved(1)
            advanceTimeBy(DISCONNECT_MS + 1)

            assertEquals(2, wakes)
            assertEquals(listOf(true, false), readings)
        }

    @Test
    fun aDisplayChangeWakesOnlyWhenTheDockVerdictFlips() =
        runTest {
            val listeners = listeners()
            listeners.displayListener.onDisplayChanged(0)
            advanceTimeBy(DISCONNECT_MS + 1)
            val afterFirstReading = wakes

            listeners.displayListener.onDisplayChanged(0)
            advanceTimeBy(DISCONNECT_MS + 1)
            assertEquals(afterFirstReading, wakes)

            docked = true
            listeners.displayListener.onDisplayChanged(0)
            advanceTimeBy(CONNECT_MS + 1)
            assertEquals(afterFirstReading + 1, wakes)
        }

    @Test
    fun aBurstOfControllerEventsWakesOnceAfterTheLast() =
        runTest {
            val listeners = listeners()

            listeners.inputDeviceListener.onInputDeviceAdded(1)
            advanceTimeBy(1_000)
            listeners.inputDeviceListener.onInputDeviceChanged(1)
            advanceTimeBy(1_000)
            listeners.inputDeviceListener.onInputDeviceRemoved(1)
            advanceTimeBy(SystemWakeListeners.DEVICE_SETTLE_MS)
            assertEquals(0, wakes)
            runCurrent()

            assertEquals(1, wakes)
            // At once, for a tick that lands before the settled one.
            assertEquals(1, changes)
        }

    @Test
    fun aRegisteredListenerHearsTheSystemUntilUnregistered() =
        runTest {
            val listeners = listeners()
            val displays = RuntimeEnvironment.getApplication().getSystemService(DisplayManager::class.java)
            listeners.register(displays, null)

            ShadowDisplayManager.addDisplay("w640dp-h480dp")
            org.robolectric.Shadows
                .shadowOf(android.os.Looper.getMainLooper())
                .idle()
            advanceTimeBy(DISCONNECT_MS + 1)
            assertEquals(1, wakes)

            listeners.unregister()
            ShadowDisplayManager.addDisplay("w640dp-h480dp")
            org.robolectric.Shadows
                .shadowOf(android.os.Looper.getMainLooper())
                .idle()
            advanceTimeBy(DISCONNECT_MS + 1)
            assertEquals(1, wakes)
        }

    private companion object {
        const val CONNECT_MS = 300L
        const val DISCONNECT_MS = 750L
    }
}
