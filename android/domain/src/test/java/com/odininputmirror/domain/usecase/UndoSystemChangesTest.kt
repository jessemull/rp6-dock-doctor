package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.usecase.UndoSystemChanges.BluetoothOutcome
import com.odininputmirror.domain.usecase.UndoSystemChanges.ExtrasOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSystemChangesTest {
    private val calls = mutableListOf<String>()

    private fun restore(
        status: PrivilegedServiceStatus = PrivilegedServiceStatus.Available,
        stopped: () -> Boolean = { true },
        healed: () -> Boolean = { true },
        extras: () -> ExtrasOutcome = { ExtrasOutcome.NothingSaved },
        bluetooth: () -> BluetoothOutcome = { BluetoothOutcome.NothingPending },
    ) = UndoSystemChanges(
        serviceStatus = { status },
        stopDaemon = {
            calls += "stop"
            stopped()
        },
        healHiddenNodes = {
            calls += "heal"
            healed()
        },
        restoreExtras = {
            calls += "extras"
            extras()
        },
        finishBluetooth = {
            calls += "bluetooth"
            bluetooth()
        },
    ).run()

    @Test
    fun runsEveryStepInOrderAndReportsSuccess() {
        val report = restore()

        assertEquals(listOf("stop", "heal", "extras", "bluetooth"), calls)
        assertTrue(report.ok)
        assertNull(report.firstResetBlocker)
    }

    @Test
    fun stopsBeforeAnyStepWhenThePrivilegedServiceIsUnavailable() {
        val report = restore(status = PrivilegedServiceStatus.AccessDenied)

        assertTrue(calls.isEmpty())
        assertFalse(report.ok)
        assertEquals(PrivilegedServiceStatus.AccessDenied, report.unavailable)
        assertEquals("Privileged Service", report.firstResetBlocker?.name)
    }

    @Test
    fun keepsGoingAfterAFailedOrThrowingStep() {
        val report =
            restore(
                stopped = { error("PServer could not deliver the mirror stop command") },
                healed = { false },
            )

        assertEquals(listOf("stop", "heal", "extras", "bluetooth"), calls)
        assertEquals(listOf(false, false, true, true), report.steps.map { it.ok })
        assertFalse(report.steps[0].detail.contains("PServer could not deliver"))
        assertEquals("Stop Forwarding", report.firstResetBlocker?.name)
    }

    @Test
    fun namesTheExtrasThatCouldNotBeRestored() {
        val report = restore(extras = { ExtrasOutcome.Remaining(setOf("b", "a")) })

        val step = report.steps.single { it.name == "Dock Extras" }
        assertFalse(step.ok)
        assertTrue(step.blocksReset)
        assertEquals("Could not restore: a, b.", step.detail)
    }

    @Test
    fun aMissingDevicePackOrBluetoothStillOffFailsWithoutBlockingReset() {
        val report =
            restore(
                extras = { ExtrasOutcome.NotLoaded("unreadable") },
                bluetooth = { BluetoothOutcome.StillOff },
            )

        assertFalse(report.ok)
        assertNull(report.firstResetBlocker)
    }

    @Test
    fun restoredExtrasAndAReEnabledBluetoothAreSuccesses() {
        val report = restore(extras = { ExtrasOutcome.Restored }, bluetooth = { BluetoothOutcome.Enabled })

        assertTrue(report.ok)
        assertEquals(
            listOf(
                "Dock extras were written back and verified.",
                "Turned Bluetooth back on after an interrupted bounce.",
            ),
            report.steps.takeLast(2).map { it.detail },
        )
    }

    @Test
    fun aThrowingExtrasOrBluetoothStepFailsAndBlocksReset() {
        val report = restore(extras = { error("x") }, bluetooth = { error("y") })

        assertEquals(listOf(true, true, false, false), report.steps.map { it.ok })
        assertEquals("Dock Extras", report.firstResetBlocker?.name)
    }
}
