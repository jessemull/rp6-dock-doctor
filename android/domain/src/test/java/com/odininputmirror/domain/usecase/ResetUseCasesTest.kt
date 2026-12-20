package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.fixtures.FakeMirrorRuntimeRepository
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.usecase.RestoreStock.BluetoothOutcome
import com.odininputmirror.domain.usecase.RestoreStock.ExtrasOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetUseCasesTest {
    private val lock = DaemonLock()
    private val settings = FakeMirrorSettingsRepository(MirrorSettings(rumbleEnabled = false, setupCompleted = true))
    private val runtime = FakeMirrorRuntimeRepository(MirrorRuntimeState(source = "/dev/input/event9"))
    private var forgot = false

    private fun reset(
        status: PrivilegedServiceStatus = PrivilegedServiceStatus.Available,
        extras: ExtrasOutcome = ExtrasOutcome.NothingSaved,
    ): PrivilegedResult<Unit> {
        val restore =
            RestoreStock(
                serviceStatus = { status },
                stopDaemon = { true },
                healHiddenNodes = { true },
                restoreExtras = { extras },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )
        return ResetProductUseCase(
            lock = lock,
            restoreStock = RestoreStockUseCase(lock, settings, restore),
            settings = settings,
            runtime = runtime,
            forgetLearned = { forgot = true },
        ).invoke()
    }

    @Test
    fun restoreStockTurnsForwardingOffAndBumpsTheResetGeneration() {
        val restore =
            RestoreStock(
                serviceStatus = { PrivilegedServiceStatus.Available },
                stopDaemon = { true },
                healHiddenNodes = { true },
                restoreExtras = { ExtrasOutcome.NothingSaved },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )

        val report = RestoreStockUseCase(lock, settings, restore).invoke()

        assertTrue(report.ok)
        assertFalse(settings.state.masterEnabled)
        assertEquals(1L, lock.resetGeneration)
    }

    @Test
    fun resetClearsSettingsAndRuntimeButKeepsSetupDoneAndForwardingOff() {
        val result = reset()

        assertEquals(PrivilegedResult.Ok(Unit), result)
        assertTrue(settings.state.rumbleEnabled)
        assertTrue(settings.state.setupCompleted)
        assertFalse(settings.state.masterEnabled)
        assertEquals(MirrorRuntimeState(), runtime.state)
        assertTrue(forgot)
        assertEquals(2L, lock.resetGeneration)
    }

    @Test
    fun resetReportsAnUnavailableServiceAndClearsNothing() {
        val result = reset(status = PrivilegedServiceStatus.Absent)

        assertEquals(
            PrivilegedResult.Failed(PrivilegedError.ServiceUnavailable(PrivilegedServiceStatus.Absent)),
            result,
        )
        assertFalse(settings.state.rumbleEnabled)
        assertFalse(forgot)
    }

    @Test
    fun resetNamesTheStepThatBlockedIt() {
        val result = reset(extras = ExtrasOutcome.Remaining(setOf("fan")))

        assertEquals(PrivilegedResult.Failed(PrivilegedError.ResetBlocked("Dock extras")), result)
        assertFalse(settings.state.rumbleEnabled)
        assertEquals("/dev/input/event9", runtime.state.source)
    }
}
