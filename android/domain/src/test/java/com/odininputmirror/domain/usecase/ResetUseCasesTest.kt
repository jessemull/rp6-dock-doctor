package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.fixtures.FakeMirrorRuntimeRepository
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.usecase.UndoSystemChanges.BluetoothOutcome
import com.odininputmirror.domain.usecase.UndoSystemChanges.ExtrasOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetUseCasesTest {
    private val lock = DaemonLock()
    private val settings = FakeMirrorSettingsRepository(MirrorSettings(homeAsBack = true, setupCompleted = true))
    private val runtime = FakeMirrorRuntimeRepository(MirrorRuntimeState(source = "/dev/input/event9"))
    private var forgot = false

    private fun reset(
        status: PrivilegedServiceStatus = PrivilegedServiceStatus.Available,
        extras: ExtrasOutcome = ExtrasOutcome.NothingSaved,
    ): PrivilegedResult<Unit> {
        val restore =
            UndoSystemChanges(
                serviceStatus = { status },
                stopDaemon = { true },
                healHiddenNodes = { true },
                restoreExtras = { extras },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )
        return ResetProductUseCase(
            lock = lock,
            turnOff = TurnOffUseCase(lock, settings, restore),
            settings = settings,
            runtime = runtime,
            forgetLearned = { forgot = true },
        ).invoke()
    }

    @Test
    fun turnOffTurnsTheMasterOffUndoesChangesAndBumpsTheResetGeneration() {
        var masterWhenStopping: Boolean? = null
        val restore =
            UndoSystemChanges(
                serviceStatus = { PrivilegedServiceStatus.Available },
                stopDaemon = {
                    masterWhenStopping = settings.state.masterEnabled
                    true
                },
                healHiddenNodes = { true },
                restoreExtras = { ExtrasOutcome.NothingSaved },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )

        var switchForgotten = false
        val report =
            TurnOffUseCase(lock, settings, restore, forgetSessionChoice = { switchForgotten = true }).invoke()

        assertTrue(report.ok)
        assertTrue(switchForgotten)
        assertEquals(false, masterWhenStopping)
        assertFalse(settings.state.masterEnabled)
        assertEquals(1L, lock.resetGeneration)
    }

    @Test
    fun aSwitchThatCannotBeSavedStillUndoesEverythingAndThenFails() {
        var restored = false
        val restore =
            UndoSystemChanges(
                serviceStatus = { PrivilegedServiceStatus.Available },
                stopDaemon = { true },
                healHiddenNodes = { true },
                restoreExtras = {
                    restored = true
                    ExtrasOutcome.NothingSaved
                },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )
        settings.masterUnsaveable = true

        assertThrows(IllegalStateException::class.java) { TurnOffUseCase(lock, settings, restore).invoke() }

        assertTrue(restored)
    }

    @Test
    fun aFailedStepIsStillReportedWhenTheSwitchCannotBeSavedEither() {
        val restore =
            UndoSystemChanges(
                serviceStatus = { PrivilegedServiceStatus.Available },
                stopDaemon = { false },
                healHiddenNodes = { true },
                restoreExtras = { ExtrasOutcome.NothingSaved },
                finishBluetooth = { BluetoothOutcome.NothingPending },
            )
        settings.masterUnsaveable = true

        assertFalse(TurnOffUseCase(lock, settings, restore).invoke().ok)
    }

    @Test
    fun aSaveThatFailsAfterTheResetStillFinishesTheReset() {
        settings.unsaveableOnceReset = true

        assertThrows(IllegalStateException::class.java) { reset() }

        assertEquals(MirrorRuntimeState(), runtime.state)
        assertTrue(forgot)
        assertTrue(settings.state.setupCompleted)
    }

    @Test
    fun resetClearsSettingsAndRuntimeButKeepsSetupDoneAndForwardingOff() {
        val result = reset()

        assertEquals(PrivilegedResult.Ok(Unit), result)
        assertFalse(settings.state.homeAsBack)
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
        assertTrue(settings.state.homeAsBack)
        assertFalse(forgot)
    }

    @Test
    fun resetNamesTheStepThatBlockedIt() {
        val result = reset(extras = ExtrasOutcome.Remaining(setOf("fan")))

        assertEquals(PrivilegedResult.Failed(PrivilegedError.ResetBlocked(RestoreStep.DockExtras)), result)
        assertTrue(settings.state.homeAsBack)
        assertEquals("/dev/input/event9", runtime.state.source)
    }
}
