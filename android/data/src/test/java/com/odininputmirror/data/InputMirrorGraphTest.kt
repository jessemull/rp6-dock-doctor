package com.odininputmirror.data

import com.odininputmirror.data.pack.HookEventLog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InputMirrorGraphTest {
    @Test
    fun clearingTheLogsForgetsTheHookEvents() {
        HookEventLog.record("dock session start")

        InputMirrorGraph(RuntimeEnvironment.getApplication(), forceDockMode = false).clearLogs()

        assertTrue(HookEventLog.snapshot().isEmpty())
    }
}
