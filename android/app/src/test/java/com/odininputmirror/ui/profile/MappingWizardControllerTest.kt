package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlSource
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import com.odininputmirror.domain.repository.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MappingWizardControllerTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val read = Layout(setOf(0x130, 0x131, 0x133, 0x134), setOf(0x00, 0x01))
    private val key = MappingKey("2dc8:3106")

    @Before
    fun installMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun pressAdvances() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the press never advanced the wizard") { controller.state.value.wizard.index == 1 }
            assertEquals(SdlSource.Button(1), controller.state.value.wizard.captured[GamepadRole.A])
        }

    @Test
    fun finishSavesWithReadFingerprintAndBumps() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val settings = FakeSettings()
            val controller = controllerWith(process = process, profiles = profiles, settings = settings)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.finishLeavingRest()
            awaitUntil("never saved") { profiles.saved != null }
            assertEquals("a:b1", profiles.saved!!.mapping.format())
            assertEquals(read, profiles.saved!!.fingerprint)
            awaitUntil("never bumped") { settings.bumps == 1 }
        }

    @Test
    fun finishWithoutPressesSavesNothing() =
        runTest(dispatcher) {
            val profiles = FakeProfiles()
            val controller = controllerWith(profiles = profiles)
            controller.openAndAwait()
            controller.finishLeavingRest()
            awaitUntil("never finished") { controller.state.value.saved }
            assertEquals(null, profiles.saved)
        }

    @Test
    fun cancelWritesNothing() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.cancel()
            scheduler.advanceUntilIdle()
            assertEquals(null, profiles.saved)
            assertTrue("capture left open", process.calls.last() == "endCapture")
        }

    @Test
    fun cancelAndWaitEndsCaptureAndCloses() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            assertTrue(controller.state.value.open)
            controller.cancelAndWait()
            scheduler.advanceUntilIdle()
            assertFalse(controller.state.value.open)
            assertTrue("endCapture" in process.calls)
        }

    @Test
    fun closeAfterSaveResetsState() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.X)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            process.deliver(CaptureResult.Button(0x134))
            awaitUntil("one press never saved") { controller.state.value.saved }
            controller.close()
            assertFalse(controller.state.value.open)
            assertEquals(null, controller.state.value.current)
        }

    @Test
    fun mappingOneControlSavesAfterOnePress() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.X)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            assertEquals(
                GamepadRole.X,
                controller.state.value.current
                    ?.role,
            )
            process.deliver(CaptureResult.Button(0x134))
            awaitUntil("one press never saved") { controller.state.value.saved }
            assertEquals(
                setOf(GamepadRole.X),
                profiles.saved
                    ?.mapping
                    ?.entries
                    ?.keys,
            )
        }

    @Test
    fun skippingTheOnlyControlLeavesWithoutSaving() =
        runTest(dispatcher) {
            val profiles = FakeProfiles()
            val controller = controllerWith(profiles = profiles)
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.X)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            controller.skip()
            awaitUntil("skip did not leave") { !controller.state.value.open }
            assertEquals(null, profiles.saved)
        }

    @Test
    fun aStepWithNoPressIsSkippedSoTheControllerAloneCanGetThrough() =
        runTest(dispatcher) {
            val controller = controllerWith(stepTimeoutMs = 150L)
            controller.openAndAwait()
            // Step timeout uses wall clock; pump the poll loop until it fires.
            awaitUntil("an idle step was never skipped") { controller.state.value.wizard.index >= 1 }
        }

    @Test
    fun mappingOneControlWithNoPressLeavesWithoutSaving() =
        runTest(dispatcher) {
            val profiles = FakeProfiles()
            val controller = controllerWith(profiles = profiles, stepTimeoutMs = 150L)
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.X)
            awaitUntil("an idle single mapping never ended") { controller.state.value.saved }
            assertEquals(null, profiles.saved)
        }

    @Test
    fun onAPadTheConsoleTranslatesPressesBecomeRemaps() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.A, asRemaps = true)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            // B's code, pressed when asked for A: B should act as A.
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("never saved") { controller.state.value.saved }
            assertEquals(null, profiles.saved)
            assertEquals(RoleTarget(GamepadRole.A), profiles.remapsSaved?.targetOf(GamepadRole.B))
        }

    @Test
    fun theTailOfAnAcceptedPressDoesNotFillTheNextStep() =
        runTest(dispatcher) {
            // A trigger reports its axis first and its digital button at the end of its travel: the
            // second event must not answer the step after the one the first answered.
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the press never advanced the wizard") { controller.state.value.wizard.index == 1 }
            // Still settling: a tail press during SETTLE_MS must be ignored.
            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()
            process.deliver(CaptureResult.Button(0x130))
            scheduler.advanceTimeBy(1_500)
            scheduler.runCurrent()
            assertEquals(1, controller.state.value.wizard.index)
        }

    @Test
    fun theScreenIsToldWhileAPressSettles() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("never said it was settling") { controller.state.value.settling }
            awaitUntil("never stopped settling") { !controller.state.value.settling }
            assertEquals(1, controller.state.value.wizard.index)
        }

    @Test
    fun pressingAControlAlreadySetSkipsTheStep() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the press never advanced the wizard") { controller.state.value.wizard.index == 1 }
            awaitUntil("never stopped settling") { !controller.state.value.settling }
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the repeat never skipped") { controller.state.value.wizard.index == 2 }
            assertEquals(false, GamepadRole.B in controller.state.value.wizard.captured)
        }

    @Test
    fun timingOutOnTheLastStepSavesWhatWasPressed() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles, stepTimeoutMs = 400L)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the press never advanced the wizard") { controller.state.value.wizard.index == 1 }
            controller.skipToIndex(controller.state.value.steps.size - 1)
            awaitUntil("the last step never timed out into a save") { controller.state.value.saved }
            assertEquals("a:b1", profiles.saved?.mapping?.format())
        }

    @Test
    fun aPressBehindAnIgnoredResultInTheSameReadIsNotLost() =
        runTest(dispatcher) {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliverAll(CaptureResult.Forwarded(1, 0x130, 1), CaptureResult.Button(0x131))
            awaitUntil("the press behind the echo was dropped") { controller.state.value.wizard.index == 1 }
        }

    @Test
    fun anAnalogAndADigitalTriggerArrivingTogetherFillOnlyTheirOwnStep() =
        runTest(dispatcher) {
            // A trigger with both an axis (BRAKE/LTRIGGER = 0x0a) and an end-of-travel button (0x138)
            // reports both for one pull; only the axis should fill LEFTTRIGGER.
            val withTriggers = Layout(read.keys + 0x138, read.axes + 0x0a)
            val process = FakeProcess()
            val controller = controllerWith(process = process, read = withTriggers)
            controller.openAndAwait()
            val lt =
                controller.state.value.steps
                    .indexOfFirst { it.role == GamepadRole.LEFTTRIGGER }
            assertTrue("LEFTTRIGGER step missing", lt >= 0)
            controller.skipToIndex(lt)
            // skipToIndex restarts listen(): wait for the fresh capture before delivering.
            awaitUntil("capture never reopened on the trigger step") { process.isCapturing }
            process.deliverAll(CaptureResult.AxisButton(0x0a, 1), CaptureResult.Button(0x138))
            awaitUntil("the trigger never filled its step") { controller.state.value.wizard.index == lt + 1 }
            awaitUntil("never stopped settling") { !controller.state.value.settling }
            scheduler.advanceTimeBy(300)
            scheduler.runCurrent()
            val wizard = controller.state.value.wizard
            assertEquals(lt + 1, wizard.index)
            // SDL axis index among the read layout's axes (0x00, 0x01, 0x0a) — not the linux code.
            assertEquals(SdlSource.Axis(2, half = 1), wizard.captured[GamepadRole.LEFTTRIGGER])
            assertEquals(false, GamepadRole.RIGHTTRIGGER in wizard.captured)
        }

    @Test
    fun reopeningCaptureAfterAnAcceptedPressShowsTheBlocker() =
        runTest(dispatcher) {
            val process = FakeProcess().apply { acceptBegins = 1 }
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliver(CaptureResult.Button(0x131))
            awaitUntil("the failed reopen was never shown") { controller.state.value.blocker != null }
            assertEquals(1, controller.state.value.wizard.index)
            assertFalse(controller.state.value.saved)
        }

    @Test
    fun aMirrorThatRefusesTheCaptureShowsTheBlocker() =
        runTest(dispatcher) {
            val process = FakeProcess().apply { refuseCapture = true }
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("the refusal was never shown") { controller.state.value.blocker != null }
            assertEquals(0, controller.state.value.wizard.index)
        }

    @Test
    fun unreadablePadsShowTheBlocker() =
        runTest(dispatcher) {
            val controller =
                MappingWizardController(
                    profiles = FakeProfiles(),
                    devices = FakeDevices(traits = null, read = null),
                    process = FakeProcess(),
                    settings = FakeSettings(),
                    runtime = FakeRuntime(),
                    scope = scope,
                    ioDispatcher = dispatcher,
                    mainDispatcher = dispatcher,
                    nowMs = { scheduler.currentTime },
                )
            controller.open("Test pad", key, startFrom = null)
            awaitUntil("blocker never shown") { controller.state.value.blocker != null }
            assertTrue(
                controller.state.value.steps
                    .isEmpty(),
            )
        }

    @Test
    fun aStickCannotBeRemappedOnItsOwn() =
        runTest(dispatcher) {
            val controller = controllerWith()
            controller.open("Test pad", key, startFrom = null, only = GamepadRole.LEFTX, asRemaps = true)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            assertTrue(controller.state.value.blocker != null)
            assertTrue(
                controller.state.value.steps
                    .isEmpty(),
            )
        }

    // ---- harness ----------------------------------------------------------------------------

    private fun controllerWith(
        process: FakeProcess = FakeProcess(),
        profiles: FakeProfiles = FakeProfiles(),
        settings: FakeSettings = FakeSettings(),
        stepTimeoutMs: Long = 60_000L,
        read: Layout = this.read,
    ) = MappingWizardController(
        profiles = profiles,
        devices = FakeDevices(odinFallbackTraits(), read),
        process = process,
        settings = settings,
        runtime = FakeRuntime(),
        scope = scope,
        stepTimeoutMs = stepTimeoutMs,
        ioDispatcher = dispatcher,
        mainDispatcher = dispatcher,
        nowMs = { scheduler.currentTime },
    )

    private fun MappingWizardController.openAndAwait() {
        open("Test pad", key, startFrom = null)
        awaitUntil("the wizard never opened") { state.value.open }
    }

    private fun MappingWizardController.skipToIndex(target: Int) {
        check(target >= 0) { "target index must be non-negative" }
        awaitUntil("never reached wizard index $target") {
            if (state.value.wizard.index >= target) {
                true
            } else {
                skip()
                scheduler.runCurrent()
                false
            }
        }
    }

    private fun awaitUntil(
        message: String,
        condition: () -> Boolean,
    ) {
        repeat(2_000) {
            scheduler.runCurrent()
            if (condition()) return
            scheduler.advanceTimeBy(5)
        }
        throw AssertionError(message)
    }

    private class FakeDevices(
        private val traits: TargetTraits? = odinFallbackTraits(),
        private val read: Layout? = Layout(emptySet(), emptySet()),
    ) : InputDeviceRepository {
        override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

        override fun targetTraits() = traits

        override fun readNodeLayout(path: String) = read
    }

    private class FakeProfiles : ProfileRepository {
        @Volatile var saved: UserProfile? = null

        override fun users(key: MappingKey) = listOfNotNull(saved)

        override fun saveUser(
            key: MappingKey,
            profile: UserProfile,
        ) {
            saved = profile
        }

        override fun clearUsers(key: MappingKey) {
            saved = null
        }

        override fun remaps(key: MappingKey) = Remaps()

        @Volatile var remapsSaved: Remaps? = null

        override fun saveRemaps(
            key: MappingKey,
            remaps: Remaps,
        ) {
            remapsSaved = remaps
        }

        override fun isMigrated(key: MappingKey) = true

        override fun markMigrated(
            key: MappingKey,
            lost: Int,
        ) = Unit

        override fun migrationLost(key: MappingKey) = 0
    }

    private class FakeRuntime : MirrorRuntimeRepository {
        override fun getRuntime() = MirrorRuntimeState(source = "/dev/input/event9")

        override fun saveStarted(
            request: MirrorStartRequest,
            startedAt: Long,
        ) = Unit

        override fun setExpectedRunning(expectedRunning: Boolean) = Unit

        override fun clear() = Unit
    }

    private class FakeSettings : MirrorSettingsRepository {
        @Volatile var bumps = 0

        override fun getSettings() = MirrorSettings()

        override fun setHomeAsBackEnabled(enabled: Boolean) = Unit

        override fun setComboHoldKillAppEnabled(enabled: Boolean) = Unit

        override fun setVirtualMouseEnabled(enabled: Boolean) = Unit

        override fun setAutoMirrorEnabled(enabled: Boolean) = Unit

        override fun setManualInternalController(guid: String?) = Unit

        override fun setManualExternalController(
            guid: String?,
            name: String?,
            id: String?,
        ) = Unit

        override fun setControllerSlotIds(
            ids: List<String>,
            names: List<String>?,
        ) = Unit

        override fun bumpConfigGeneration() {
            bumps++
        }

        override fun setMasterEnabled(enabled: Boolean) = Unit

        override fun setManualModeOverride(mode: com.odininputmirror.domain.model.PadMode?) = Unit

        override fun setConnectDebounceMs(ms: Long) = Unit

        override fun setDisconnectDebounceMs(ms: Long) = Unit

        override fun setRumbleEnabled(enabled: Boolean) = Unit

        override fun setRumbleStrength(strength: Int) = Unit

        override fun setHookPackageNames(packages: List<String>) = Unit

        override fun setSystemExtrasEnabled(enabled: Boolean) = Unit

        override fun setEnabledSystemExtraIds(ids: List<String>) = Unit

        override fun setSetupCompleted(completed: Boolean) = Unit

        override fun resetToDefaults() = Unit
    }

    private class FakeProcess : MirrorProcessRepository {
        val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

        @Volatile private var pending: List<CaptureResult>? = null

        @Volatile private var capturing = false
        val isCapturing: Boolean get() = capturing

        /** Makes the daemon refuse to open a capture, as it does when the mirror is not running. */
        @Volatile var refuseCapture = false

        /** How many successful beginCapture calls to allow before the next one fails. */
        @Volatile var acceptBegins: Int = Int.MAX_VALUE
        private var begins = 0

        fun deliver(result: CaptureResult) {
            check(capturing) { "deliver before capture opened — advance the test dispatcher first" }
            pending = listOf(result)
        }

        /** Several results landing in the log between two polls, read back in one go. */
        fun deliverAll(vararg results: CaptureResult) {
            check(capturing) { "deliverAll before capture opened — advance the test dispatcher first" }
            pending = results.toList()
        }

        override fun readCaptures(offset: Long): CaptureRead {
            val next = pending ?: return CaptureRead(offset = offset)
            pending = null
            return CaptureRead(results = next, offset = offset + next.size)
        }

        override fun clearCaptures() {
            calls += "clearCaptures"
            capturing = false
            pending = null
        }

        override fun beginCapture(kind: CaptureKind): Boolean {
            calls += "beginCapture"
            val attempt = ++begins
            if (refuseCapture || attempt > acceptBegins) return false
            capturing = true
            return true
        }

        override fun endCapture(): Boolean {
            calls += "endCapture"
            capturing = false
            return true
        }

        override fun start(request: MirrorStartRequest) = Unit

        override fun stop() = Unit

        override fun isRunning() = true

        override fun clearProcessFiles() = Unit

        override fun healOrphanedHideNodes() = Unit

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
        ) = true

        override fun appliedConfigGeneration(): Long? = 0L

        override fun sendRumble(
            slot: Int,
            strong: Int,
            weak: Int,
            durationMs: Int,
        ): Boolean = true
    }
}
