package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.SdlSource
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.profile.faceLink
import com.odininputmirror.domain.profile.faceScreenRole
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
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
import org.junit.Assert.assertNull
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
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("the press never advanced the wizard") { controller.state.value.wizard.index == 1 }
            assertEquals(SdlSource.Button(1), controller.state.value.wizard.captured[GamepadRole.A])
        }

    @Test
    fun finishSavesWithReadFingerprintAndBumps() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val settings = FakeSettings()
            val bumpsWhenSaved = mutableListOf<Int>()
            val controller =
                controllerWith(process, profiles, settings, onSaved = { bumpsWhenSaved += settings.bumps })
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.finishLeavingRest()
            awaitUntil("never saved") { profiles.saved != null }
            assertEquals("a:b1", profiles.saved!!.mapping.format())
            assertEquals(read, profiles.saved!!.fingerprint)
            awaitUntil("never bumped") { settings.bumps == 1 }
            assertEquals("told once, after the new generation is stored", listOf(1), bumpsWhenSaved)
        }

    @Test
    fun aRefusedSaveIsNotReportedAsSaved() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles().apply { refuse = true }
            val controller = controllerWith(process = process, profiles = profiles)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.finishLeavingRest()
            awaitUntil("never finished") { controller.state.value.saved }
            assertEquals(true, controller.state.value.saveRefused)
        }

    @Test
    fun finishWithoutPressesSavesNothing() =
        runWizardTest {
            val profiles = FakeProfiles()
            val controller = controllerWith(profiles = profiles)
            controller.openAndAwait()
            controller.finishLeavingRest()
            awaitUntil("never finished") { controller.state.value.saved }
            assertEquals(null, profiles.saved)
        }

    @Test
    fun cancelWritesNothing() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.cancel()
            scheduler.advanceUntilIdle()
            assertEquals(null, profiles.saved)
            assertTrue("capture left open", process.calls.last() == "endCapture")
        }

    @Test
    fun cancelAndWaitEndsCaptureAndCloses() =
        runWizardTest {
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
    fun onAPadTheConsoleTranslatesPressesBecomeRemaps() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open("Test pad", key, startFrom = null, asRemaps = true, roleOf = ::roleOf)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            // B's code, pressed when asked for A: B should act as A.
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            // A's code, pressed when asked for B: A should act as B. Early Save must keep both.
            process.tap(0x130)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 2 }
            controller.done()
            awaitUntil("never asked") { controller.state.value.confirming }
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            assertEquals(null, profiles.saved)
            assertEquals(RoleTarget(GamepadRole.B), profiles.remapsSaved?.targetOf(GamepadRole.A))
            assertEquals(RoleTarget(GamepadRole.A), profiles.remapsSaved?.targetOf(GamepadRole.B))
        }

    @Test
    fun aThreeWayFixSavesEachPressedButtonAsTheOneAskedForAndARepeatChangesNothing() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)

            suspend fun mapThree(): Remaps? {
                controller.open("Test pad", key, startFrom = null, asRemaps = true, roleOf = ::roleOf)
                awaitUntil("the wizard never opened") { controller.state.value.open }
                // Asked for A, B, X: the buttons now giving B, X and A.
                listOf(0x131, 0x133, 0x130).forEachIndexed { index, code ->
                    awaitUntil("never listened") { process.isCapturing }
                    process.tap(code)
                    awaitUntil("never advanced") { controller.state.value.wizard.index == index + 1 }
                }
                controller.finishLeavingRest()
                awaitUntil("never saved") { controller.state.value.saved }
                controller.close()
                return profiles.remapsSaved
            }

            val first = checkNotNull(mapThree())
            assertEquals(RoleTarget(GamepadRole.A), first.targetOf(GamepadRole.B))
            assertEquals(RoleTarget(GamepadRole.B), first.targetOf(GamepadRole.X))
            assertEquals(RoleTarget(GamepadRole.X), first.targetOf(GamepadRole.A))
            assertEquals(first, mapThree())
        }

    @Test
    fun pressingBSavesBWhenTheDatabaseSwapsTheFaceRoles() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            val link =
                faceLink(
                    SdlMapping.parseFields(listOf("a:b1", "b:b0", "x:b4", "y:b3")),
                    Layout(setOf(0x130, 0x131, 0x132, 0x133, 0x134, 0x136, 0x137), emptySet()),
                )
            assertEquals(GamepadRole.B, link.profileRole(GamepadRole.A))
            controller.open(
                "Test pad",
                key,
                startFrom = null,
                asRemaps = true,
                faceLink = link,
                roleOf = { code -> faceScreenRole(code) },
            )
            awaitUntil("the wizard never opened") { controller.state.value.open }
            // The walk asks for the button the screen calls A, then B. Pressing each one leaves both as themselves.
            process.tap(0x130)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 2 }
            controller.done()
            awaitUntil("never asked") { controller.state.value.confirming }
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            assertEquals(RoleTarget(GamepadRole.B), profiles.remaps(key).targetOf(GamepadRole.B))
            assertEquals(RoleTarget(GamepadRole.A), profiles.remaps(key).targetOf(GamepadRole.A))
            assertEquals(null, profiles.remapsSaved?.map?.get(GamepadRole.A))
            assertEquals(null, profiles.remapsSaved?.map?.get(GamepadRole.B))
        }

    @Test
    fun pressToMapOnASwappedPadKeepsRemapsAlreadySaved() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val link =
                faceLink(
                    SdlMapping.parseFields(listOf("a:b1", "b:b0", "x:b4", "y:b3")),
                    Layout(setOf(0x130, 0x131, 0x132, 0x133, 0x134, 0x136, 0x137), emptySet()),
                )
            // Screen Y acts as the left bumper. Stored under the profile role that button fills.
            profiles.saveRemaps(
                key,
                link.profileRemaps(Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.LEFTSHOULDER))),
            )
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open(
                "Test pad",
                key,
                startFrom = null,
                asRemaps = true,
                faceLink = link,
                roleOf = { code -> faceScreenRole(code) },
            )
            awaitUntil("the wizard never opened") { controller.state.value.open }
            process.tap(0x130)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 2 }
            controller.done()
            awaitUntil("never asked") { controller.state.value.confirming }
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            val saved = profiles.remaps(key)
            assertEquals(RoleTarget(GamepadRole.A), saved.targetOf(GamepadRole.A))
            assertEquals(RoleTarget(GamepadRole.B), saved.targetOf(GamepadRole.B))
            assertEquals(
                RoleTarget(GamepadRole.LEFTSHOULDER),
                link.screenRemaps(saved).targetOf(GamepadRole.Y),
            )
        }

    @Test
    fun savingPressToMapKeepsRemapsAlreadyMadeOnTheBrowseScreen() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            profiles.saveRemaps(key, Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A)))
            val controller = controllerWith(process = process, profiles = profiles)
            controller.open("Test pad", key, startFrom = null, asRemaps = true, roleOf = ::roleOf)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            assertEquals(RoleTarget(GamepadRole.A), profiles.remapsSaved?.targetOf(GamepadRole.B))
            assertEquals(RoleTarget(GamepadRole.A), profiles.remapsSaved?.targetOf(GamepadRole.Y))
        }

    @Test
    fun remapModeSaveUsesTheArrivingRoleRatherThanLayoutMatching() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            profiles.saveRemaps(key, Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A)))
            val controller = controllerWith(process = process, profiles = profiles)
            // No roleOf, so nothing may turn 0x131 into B.
            controller.open("Test pad", key, startFrom = null, asRemaps = true)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            process.tap(0x131)
            // With no role for the press there is nothing to save, so the step says so and stays.
            awaitUntil("never refused") { controller.state.value.wizard.notice != null }
            assertEquals(0, controller.state.value.wizard.index)
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            assertEquals(RoleTarget(GamepadRole.A), profiles.remaps(key).targetOf(GamepadRole.A))
            assertEquals(RoleTarget(GamepadRole.A), profiles.remaps(key).targetOf(GamepadRole.Y))
        }

    @Test
    fun savingAProfileKeepsRemapsAlreadyMadeOnTheBrowseScreen() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            profiles.saveRemaps(key, Remaps().with(GamepadRole.Y, RoleTarget(GamepadRole.A)))
            val controller = controllerWith(process = process, profiles = profiles)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.finishLeavingRest()
            awaitUntil("never saved") { profiles.saved != null }
            assertEquals(RoleTarget(GamepadRole.A), profiles.remaps(key).targetOf(GamepadRole.Y))
        }

    @Test
    fun aStepIsAnsweredOnlyOnceEverythingIsLetGo() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("never listened") { process.isCapturing }
            process.deliver(press(0x131, down = true))
            scheduler.advanceTimeBy(500)
            scheduler.runCurrent()
            assertEquals(0, controller.state.value.wizard.index)
            process.deliver(press(0x131, down = false))
            awaitUntil("letting go never answered the step") { controller.state.value.wizard.index == 1 }
        }

    @Test
    fun holdingAControlPausesAndMapsNothing() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("never listened") { process.isCapturing }
            process.deliver(press(0x131, down = true))
            awaitUntil("holding never paused") { controller.state.value.paused }
            assertEquals(0, controller.state.value.wizard.index)
            assertFalse(GamepadRole.A in controller.state.value.wizard.captured)
        }

    @Test
    fun aClickOnATiltStepIsRefusedWithAHint() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            val tilt =
                controller.state.value.steps
                    .indexOfFirst { it.role == GamepadRole.LEFTX }
            controller.skipToIndex(tilt)
            awaitUntil("capture never reopened on the tilt step") { process.isCapturing }
            process.tap(0x131)
            awaitUntil(
                "the click was never refused",
            ) {
                controller.state.value.wizard.notice
                    ?.startsWith("Tilt") == true
            }
            assertEquals(tilt, controller.state.value.wizard.index)
            awaitUntil("capture never reopened") { process.isCapturing }
            process.deliverAll(axisPress(0x00, 1, down = true), axisPress(0x00, 1, down = false))
            awaitUntil("the tilt never answered the step") { controller.state.value.wizard.index == tilt + 1 }
            assertEquals(SdlSource.Axis(0), controller.state.value.wizard.captured[GamepadRole.LEFTX])
        }

    @Test
    fun aPressBehindAnIgnoredResultInTheSameReadIsNotLost() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.deliverAll(CaptureResult.Forwarded(1, 0x130, 1), press(0x131, true), press(0x131, false))
            awaitUntil("the press behind the echo was dropped") { controller.state.value.wizard.index == 1 }
        }

    @Test
    fun anAnalogAndADigitalTriggerArrivingTogetherFillOnlyTheirOwnStep() =
        runWizardTest {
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
            process.deliverAll(
                axisPress(0x0a, 1, down = true),
                press(0x138, down = true),
                press(0x138, down = false),
                axisPress(0x0a, 1, down = false),
            )
            awaitUntil("the trigger never filled its step") {
                GamepadRole.LEFTTRIGGER in controller.state.value.wizard.captured
            }
            scheduler.advanceTimeBy(300)
            scheduler.runCurrent()
            val wizard = controller.state.value.wizard
            // Earlier buttons were skipped, so the walk goes back to the first of those.
            assertEquals(0, wizard.index)
            // SDL axis index among the read layout's axes (0x00, 0x01, 0x0a) — not the linux code.
            assertEquals(SdlSource.Axis(2, half = 1), wizard.captured[GamepadRole.LEFTTRIGGER])
            assertEquals(false, GamepadRole.RIGHTTRIGGER in wizard.captured)
        }

    @Test
    fun aCaptureThatCannotReopenPausesAndKeepsWhatWasMapped() =
        runWizardTest {
            val process = FakeProcess().apply { acceptBegins = 1 }
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("the failed reopen was never shown") { controller.state.value.interrupted }
            assertTrue(controller.state.value.paused)
            assertNull(controller.state.value.blocker)
            assertEquals(1, controller.state.value.wizard.index)

            // Still gone: the step moves, and nothing is lost.
            controller.skip()
            awaitUntil("the second failure was never shown") {
                controller.state.value.interrupted && controller.state.value.wizard.index == 2
            }

            process.acceptBegins = Int.MAX_VALUE
            controller.resume()
            awaitUntil("never listened again") { process.isCapturing }
            assertFalse(controller.state.value.interrupted)

            controller.done()
            assertTrue(controller.state.value.confirming)
            assertEquals(SdlSource.Button(1), controller.state.value.wizard.captured[GamepadRole.A])
        }

    @Test
    fun aMirrorThatRefusesTheCaptureShowsTheBlocker() =
        runWizardTest {
            val process = FakeProcess().apply { refuseCapture = true }
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("the refusal was never shown") { controller.state.value.blocker != null }
            assertEquals(0, controller.state.value.wizard.index)
        }

    @Test
    fun aSecondMappingRefusedAtItsFirstCaptureShowsTheBlocker() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("never listened") { process.isCapturing }
            controller.cancelAndWait()

            process.refuseCapture = true
            controller.openAndAwait()

            awaitUntil("the refusal was never shown") { controller.state.value.blocker != null }
            assertFalse(controller.state.value.interrupted)
        }

    @Test
    fun unreadablePadsShowTheBlocker() =
        runWizardTest {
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
    fun onATranslatedPadTheSticksAreStillAskedFor() =
        runWizardTest {
            val controller = controllerWith()
            controller.open("Test pad", key, startFrom = null, asRemaps = true)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            val roles =
                controller.state.value.steps
                    .map { it.role }
            assertTrue(GamepadRole.LEFTX in roles)
            assertTrue(GamepadRole.LEFTY in roles)
            assertTrue(GamepadRole.LEFTSTICK in roles)
            assertTrue(GamepadRole.RIGHTX in roles)
            assertTrue(GamepadRole.RIGHTY in roles)
            assertTrue(GamepadRole.RIGHTSTICK in roles)
        }

    @Test
    fun aRefusedPressKeepsTheStepAndSaysWhy() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            awaitUntil("never reopened") { process.isCapturing }
            process.tap(0x2c0)
            awaitUntil("the refusal was never shown") { controller.state.value.wizard.notice != null }
            scheduler.advanceTimeBy(60_000)
            scheduler.runCurrent()
            assertEquals(1, controller.state.value.wizard.index)
        }

    @Test
    fun aWaitingStepNeverMovesOnButKeepsItsCaptureAlive() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("never listened") { process.isCapturing }
            scheduler.advanceTimeBy(45_000)
            scheduler.runCurrent()
            assertEquals(0, controller.state.value.wizard.index)
            assertTrue(process.calls.count { it == "beginCapture" } >= 3)
        }

    @Test
    fun homePausesAndResumeListensAgain() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("never listened") { process.isCapturing }
            process.tap(0x13c)
            awaitUntil("Home never paused") { controller.state.value.paused }
            awaitUntil("the capture was left open") { !process.isCapturing }
            assertEquals(0, controller.state.value.wizard.index)
            controller.resume()
            awaitUntil("resume never listened") { process.isCapturing && !controller.state.value.paused }
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
        }

    @Test
    fun theLastControlLeadsToAReviewAndOnlySaveWrites() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val controller = controllerWith(process = process, profiles = profiles)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.skipToIndex(controller.state.value.steps.size)
            awaitUntil("never asked whether to save") { controller.state.value.confirming }
            assertFalse(process.isCapturing)
            scheduler.advanceTimeBy(60_000)
            scheduler.runCurrent()
            assertEquals(null, profiles.saved)
            assertEquals(CaptureResult.Button(0x131), controller.state.value.wizard.pressed[GamepadRole.A])
            controller.finishLeavingRest()
            awaitUntil("never saved") { profiles.saved != null }
        }

    @Test
    fun redoingFromTheReviewAsksForThatControlThenReturns() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            awaitUntil("never reopened") { process.isCapturing }
            process.tap(0x130)
            awaitUntil("B never set") { controller.state.value.wizard.index == 2 }
            controller.skipToIndex(controller.state.value.steps.size)
            awaitUntil("never asked whether to save") { controller.state.value.confirming }
            controller.keepGoing()
            assertTrue(controller.state.value.paused)
            assertFalse(controller.state.value.confirming)
            controller.redo(GamepadRole.A)
            awaitUntil("redo never listened") {
                process.isCapturing &&
                    controller.state.value.current
                        ?.role == GamepadRole.A
            }
            // B's control, now pressed for A: both roles keep it, and the walk resumes at the
            // earliest control that was skipped.
            process.tap(0x130)
            awaitUntil("redo never returned") {
                controller.state.value.current
                    ?.role == GamepadRole.X
            }
            val wizard = controller.state.value.wizard
            assertEquals(CaptureResult.Button(0x130), wizard.pressed[GamepadRole.A])
            assertEquals(SdlSource.Button(0), wizard.captured[GamepadRole.B])
            assertFalse(controller.state.value.confirming)
        }

    @Test
    fun holdingL1AndR1StepBackAndOnByWhatTheyAreNow() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            val roles = mapOf(0x136 to GamepadRole.LEFTSHOULDER, 0x137 to GamepadRole.RIGHTSHOULDER)
            controller.open("Test pad", key, startFrom = null, roleOf = { roles[it] })
            awaitUntil("never listened") { process.isCapturing }
            process.deliver(press(0x137, down = true))
            awaitUntil("holding R1 never moved on") { controller.state.value.wizard.index == 1 }
            // Kept held, it goes on: every 0.4s, then faster.
            awaitUntil("holding R1 never went on") { controller.state.value.wizard.index == 4 }
            process.deliver(press(0x137, down = false))
            awaitUntil("letting go never ended the hold") { controller.state.value.held == null }
            process.deliver(press(0x136, down = true))
            awaitUntil("holding L1 never went back") { controller.state.value.wizard.index == 3 }
            assertFalse(controller.state.value.paused)
            assertTrue(
                controller.state.value.wizard.captured
                    .isEmpty(),
            )
        }

    @Test
    fun doneAsksAndKeepGoingListensAgainWhereItWas() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }
            controller.done()
            awaitUntil("never asked") { controller.state.value.confirming && !process.isCapturing }
            controller.keepGoing()
            awaitUntil("never listened again") { process.isCapturing && !controller.state.value.confirming }
            assertEquals(1, controller.state.value.wizard.index)
        }

    // ---- harness ----------------------------------------------------------------------------

    @Test
    fun leavingTheScreenClosesTheCaptureAndStopsRenewingIt() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.openAndAwait()
            awaitUntil("capture never opened") { process.isCapturing }

            controller.setShown(false)
            awaitUntil("capture left open") { !process.isCapturing }
            val begun = process.calls.count { it == "beginCapture" }
            scheduler.advanceTimeBy(60_000)
            scheduler.runCurrent()

            assertTrue(controller.state.value.paused)
            assertEquals(begun, process.calls.count { it == "beginCapture" })
        }

    @Test
    fun openingOffScreenListensToNothing() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.setShown(false)
            controller.open("Test pad", key, startFrom = null)
            awaitUntil("the wizard never opened") { controller.state.value.open }
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()

            assertTrue(controller.state.value.paused)
            assertFalse("beginCapture" in process.calls)
        }

    @Test
    fun aSaveUnderWayIsNotStartedTwice() =
        runWizardTest {
            val process = FakeProcess()
            val profiles = FakeProfiles()
            val settings = FakeSettings()
            val controller = controllerWith(process = process, profiles = profiles, settings = settings)
            controller.openAndAwait()
            process.tap(0x131)
            awaitUntil("never advanced") { controller.state.value.wizard.index == 1 }

            controller.finishLeavingRest()
            assertTrue(controller.state.value.saving)
            controller.finishLeavingRest()
            awaitUntil("never saved") { controller.state.value.saved }
            scheduler.advanceUntilIdle()

            assertEquals(1, settings.bumps)
        }

    @Test
    fun aSaveThatOutlivesTheScreenDoesNotMarkTheClosedOneSaved() =
        runWizardTest {
            val controller = controllerWith()
            controller.openAndAwait()
            controller.finishLeavingRest()
            controller.close()
            scheduler.advanceUntilIdle()

            assertFalse(controller.state.value.saved)
        }

    @Test
    fun cancellingWhileTheWizardIsStillReadingLeavesItClosed() =
        runWizardTest {
            val process = FakeProcess()
            val controller = controllerWith(process = process)
            controller.opening("Test pad")
            controller.open("Test pad", key, startFrom = null)
            controller.cancel()
            scheduler.advanceTimeBy(1_000)
            scheduler.runCurrent()

            assertFalse(controller.state.value.open)
            assertFalse("beginCapture" in process.calls)
        }

    /** Cancel the listening loop before runTest drains the scheduler: a waiting step never ends on its own. */
    private fun runWizardTest(block: suspend kotlinx.coroutines.test.TestScope.() -> Unit) =
        runTest(dispatcher) {
            try {
                block()
            } finally {
                scope.cancel()
                scheduler.advanceUntilIdle()
            }
        }

    @Test
    fun aDockPadIsAskedForTheRearButtons() =
        runWizardTest {
            val controller = controllerWith()
            controller.open("Test pad", key, startFrom = null, player = 2, sourcePath = "/dev/input/event9")
            awaitUntil("the wizard never opened") {
                controller.state.value.steps
                    .isNotEmpty()
            }
            assertTrue(
                controller.state.value.steps
                    .any { it.role == GamepadRole.M1 },
            )
        }

    private fun controllerWith(
        process: FakeProcess = FakeProcess(),
        profiles: FakeProfiles = FakeProfiles(),
        settings: FakeSettings = FakeSettings(),
        read: Layout = this.read,
        onSaved: () -> Unit = {},
    ) = MappingWizardController(
        profiles = profiles,
        devices = FakeDevices(odinFallbackTraits(), read),
        process = process,
        settings = settings,
        runtime = FakeRuntime(),
        scope = scope,
        ioDispatcher = dispatcher,
        mainDispatcher = dispatcher,
        nowMs = { scheduler.currentTime },
        onSaved = onSaved,
    )

    private fun MappingWizardController.openAndAwait() {
        open("Test pad", key, startFrom = null)
        awaitUntil("the wizard never opened") { state.value.open }
    }

    private fun roleOf(code: Int): GamepadRole? =
        when (code) {
            0x130 -> GamepadRole.A
            0x131 -> GamepadRole.B
            0x133 -> GamepadRole.X
            0x134 -> GamepadRole.Y
            else -> null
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

        override fun dockPadTraits() = DOCK_PAD_TRAITS.copy(rearKeys = true)

        override fun readNodeLayout(path: String) = read
    }

    private class FakeProfiles : ProfileRepository {
        @Volatile var saved: UserProfile? = null

        var refuse = false

        override fun users(key: MappingKey) = listOfNotNull(saved)

        override fun saveUser(
            key: MappingKey,
            profile: UserProfile,
        ): Boolean {
            if (refuse) return false
            saved = profile
            return true
        }

        override fun clearUsers(key: MappingKey): Boolean {
            saved = null
            return true
        }

        override fun remaps(key: MappingKey) = remapsSaved ?: Remaps()

        @Volatile var remapsSaved: Remaps? = null

        override fun saveRemaps(
            key: MappingKey,
            remaps: Remaps,
        ): Boolean {
            remapsSaved = remaps
            return true
        }
    }

    private class FakeRuntime : MirrorRuntimeRepository {
        override fun getRuntime() = MirrorRuntimeState(source = "/dev/input/event9")

        override fun saveStarted(
            request: MirrorStartRequest,
            startedAt: Long,
        ) = Unit

        override fun setExpectedRunning(expectedRunning: Boolean) = Unit

        override fun saveSeats(seats: com.odininputmirror.domain.model.MirrorSeats) = Unit

        override fun saveStartedExtraPads(pads: List<com.odininputmirror.domain.model.ExtraPadSlot>) = Unit

        override fun clear() = Unit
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

        /** A button pressed and let go, read back in one go. */
        fun tap(code: Int) = deliverAll(press(code, down = true), press(code, down = false))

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

        override fun beginCapture(
            kind: CaptureKind,
            player: Int,
        ): Boolean {
            calls += "beginCapture"
            val attempt = ++begins
            if (refuseCapture || attempt > acceptBegins) return false
            capturing = true
            return true
        }

        override fun endCapture(player: Int): Boolean {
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
            extraMappings: Map<Int, ControllerMapping>,
        ) = true

        override fun appliedConfigGeneration(): Long? = 0L
    }
}

private fun press(
    code: Int,
    down: Boolean,
) = CaptureResult.Press(axis = false, code, 0, down)

private fun axisPress(
    code: Int,
    sign: Int,
    down: Boolean,
) = CaptureResult.Press(axis = true, code, sign, down)
