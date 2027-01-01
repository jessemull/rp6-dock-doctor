package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.fixtures.FakeMirrorRuntimeRepository
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.repository.DockStateRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorUseCaseTest {
    /**
     * The start records WHICH mirror runs, never the option flags: those are the user's settings,
     * and the request carries the values from the start of the tick. Writing them back undid a
     * toggle flipped while the launch was in flight (the request still said the old value).
     */
    @Test
    fun startMirrorStartsProcessThenPersistsWhichMirrorStarted() {
        val process = FakeMirrorProcessRepository()
        val runtime = FakeMirrorRuntimeRepository()
        val extra =
            ExtraPadSlot(
                slot = 2,
                source = "/dev/input/event10",
                sourceStableId = "uniq/p2",
                hideNodes = listOf("/dev/input/event11"),
            )
        val request =
            mirrorRequest(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                sourceGuid = "external-guid",
                targetGuid = "local-guid",
                homeAsBack = true,
                selectR1Home = true,
                extraPads = listOf(extra),
            ).copy(hideNodes = listOf("/dev/input/event12"))

        StartMirrorUseCase(process, runtime, nowMillis = { 1234L })(request)

        assertEquals(listOf(request), process.startRequests)
        assertEquals(
            MirrorRuntimeState(
                source = "/dev/input/event9",
                target = "/dev/input/event2",
                sourceGuid = "external-guid",
                targetGuid = "local-guid",
                expectedRunning = true,
                startedAt = 1234L,
                startedHideNodes = listOf("/dev/input/event12"),
                startedExtraPads = listOf(extra),
            ),
            runtime.state,
        )
    }

    @Test
    fun stopMirrorStopsProcessClearsFilesAndMarksMirrorAsNotExpected() {
        val process = FakeMirrorProcessRepository()
        val runtime = FakeMirrorRuntimeRepository(runningRuntime())

        StopMirrorUseCase(process, runtime)()

        assertEquals(1, process.stopCount)
        assertEquals(1, process.clearProcessFilesCount)
        assertFalse(runtime.state.expectedRunning)
    }

    @Test
    fun stopMirrorStillClearsFilesAndMarksNotExpectedWhenStopFails() {
        val process = FakeMirrorProcessRepository(throwOnStop = true)
        val runtime = FakeMirrorRuntimeRepository(runningRuntime())

        runCatching { StopMirrorUseCase(process, runtime)() }

        assertEquals(1, process.stopCount)
        assertEquals(1, process.clearProcessFilesCount)
        assertFalse(runtime.state.expectedRunning)
    }

    @Test
    fun getMirrorStatusReturnsRunningCheckAndPersistedSettings() {
        val process = FakeMirrorProcessRepository(running = true)
        val settings =
            FakeMirrorSettingsRepository(
                MirrorSettings(selectL1Back = false, homeAsBack = true, selectR1Home = false),
            )
        val runtime =
            FakeMirrorRuntimeRepository(
                runningRuntime().copy(sourceGuid = "external-guid", targetGuid = "local-guid"),
            )

        val status = GetMirrorStatusUseCase(process, settings, runtime, FakeDockStateRepository(docked = true))()

        assertTrue(status.running)
        assertTrue(status.expectedRunning)
        assertEquals("/dev/input/event9", status.source)
        assertEquals("/dev/input/event2", status.target)
        assertEquals("external-guid", status.sourceGuid)
        assertEquals("local-guid", status.targetGuid)
        assertTrue(status.homeAsBack)
        assertFalse(status.selectR1Home)
        assertTrue(status.docked)
        assertEquals(1, process.isRunningCount)
    }

    @Test
    fun aControllerOneWaitingWhileTheRetroidsControlsPlayIsStillHeld() {
        val waiting = ExtraPadSlot(1, "/dev/input/event9")
        val other = ExtraPadSlot(2, "/dev/input/event10")
        val runtime =
            FakeMirrorRuntimeRepository(
                runningRuntime().copy(source = null, pausedPlayerOne = waiting, startedExtraPads = listOf(other)),
            )
        val settings = FakeMirrorSettingsRepository()
        val dock = FakeDockStateRepository(docked = true)

        fun status(running: Boolean) =
            GetMirrorStatusUseCase(FakeMirrorProcessRepository(running), settings, runtime, dock)()

        assertEquals(setOf(waiting.source, other.source), status(running = true).forwardedSources.toSet())
        assertEquals(waiting, status(running = true).heldPlayerOne)
        assertEquals(emptyList<String>(), status(running = false).forwardedSources)
        assertNull(status(running = false).heldPlayerOne)
    }

    @Test
    fun getMirrorStatusCarriesTheSupervisorViewAndWhatTheCallerRead() {
        val process = FakeMirrorProcessRepository(running = false)
        val settings = FakeMirrorSettingsRepository()
        val view = SupervisorView(padMode = PadMode.TvPad, daemonIncompatible = true)

        val status =
            GetMirrorStatusUseCase(
                process,
                settings,
                FakeMirrorRuntimeRepository(),
                FakeDockStateRepository(),
            )(running = true, docked = true, supervisor = view)

        assertEquals(view, status.supervisor)
        assertTrue(status.running)
        assertTrue(status.docked)
        assertEquals(0, process.isRunningCount)
    }

    @Test
    fun setMirrorOptionsPersistIndividualFlagsWithoutChangingOtherSettings() {
        val settings =
            FakeMirrorSettingsRepository(
                MirrorSettings(selectR1Home = false, selectL1Back = false, manualExternalGuid = "picked"),
            )

        SetHomeAsBackEnabledUseCase(settings)(true)
        SetSelectR1HomeEnabledUseCase(settings)(true)
        SetVirtualMouseEnabledUseCase(settings)(true)
        SetSelectL1BackEnabledUseCase(settings)(false)

        assertTrue(settings.state.homeAsBack)
        assertTrue(settings.state.selectR1Home)
        assertTrue(settings.state.virtualMouse)
        assertFalse(settings.state.selectL1Back)
        assertEquals("picked", settings.state.manualExternalGuid)
    }

    @Test
    fun startMirrorPropagatesVirtualMouseFlagWithoutRecordingIt() {
        val process = FakeMirrorProcessRepository()
        val runtime = FakeMirrorRuntimeRepository()
        val request = mirrorRequest(virtualMouse = true)

        StartMirrorUseCase(process, runtime, nowMillis = { 1L })(request)

        assertTrue(process.startRequests.single().virtualMouse)
        assertEquals("/dev/input/event9", runtime.state.source)
    }

    @Test
    fun getMirrorStatusFlagsSettingsFromANewerVersion() {
        val settings = FakeMirrorSettingsRepository().apply { schemaSupported = false }

        val status =
            GetMirrorStatusUseCase(
                FakeMirrorProcessRepository(running = false),
                settings,
                FakeMirrorRuntimeRepository(),
                FakeDockStateRepository(),
            )()

        assertTrue(status.settingsTooNew)
    }

    @Test
    fun getMirrorStatusReflectsVirtualMouseSetting() {
        val process = FakeMirrorProcessRepository(running = true)
        val settings =
            FakeMirrorSettingsRepository(
                MirrorSettings(selectR1Home = false, selectL1Back = false, virtualMouse = true),
            )

        val status =
            GetMirrorStatusUseCase(process, settings, FakeMirrorRuntimeRepository(), FakeDockStateRepository())()

        assertTrue(status.virtualMouse)
    }

    @Test
    fun autoMirrorPropagatesVirtualMouseFlagIntoStartRequest() {
        val firstExternal = externalController(path = "/dev/input/event9", guid = "first-external")
        val local = localController(path = "/dev/input/event2", guid = "odin-internal")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, firstExternal),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false, virtualMouse = true),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    sourceGuid = "first-external",
                    targetGuid = "odin-internal",
                    virtualMouse = true,
                ),
            ),
            decision,
        )
    }

    @Test
    fun autoMirrorHasNothingToDoWithoutAnInternalController() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(externalController()),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorPrefersTheManuallyPickedExternalController() {
        val virtualMouse = externalController(path = "/dev/input/event5", guid = "virtual-mouse", controllerNumber = 2)
        val realPad = externalController(path = "/dev/input/event9", guid = "real-pad", controllerNumber = 3)

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), virtualMouse, realPad),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "real-pad",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(mirrorRequest(source = "/dev/input/event9", sourceGuid = "real-pad")),
            decision,
        )
    }

    // As on a real RP5: the virtual mouse and the external pad's twin are both 2022:3001, so their
    // guids are identical and the mouse, listed first, wins any match on the guid alone.
    @Test
    fun autoMirrorTellsThePickedPadFromADeviceSharingItsGuidByName() {
        val sharedGuid = "00000000000030010000000000002022"
        val virtualMouse =
            externalController(
                path = "/dev/input/event9",
                guid = sharedGuid,
                controllerNumber = 2,
                name = "Retroid Pocket Virtual Mouse",
            )
        val pad =
            externalController(
                path = "/dev/input/event11",
                guid = sharedGuid,
                controllerNumber = 3,
                name = "Nintendo Switch Pro Controller",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), virtualMouse, pad),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = sharedGuid,
                        manualExternalName = "Nintendo Switch Pro Controller",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(mirrorRequest(source = "/dev/input/event11", sourceGuid = sharedGuid)),
            decision,
        )
    }

    @Test
    fun autoMirrorTellsTwoPadsOfOneModelApartByTheirStableId() {
        // Both republished by the firmware: same twin guid, same name. Only the id says which one.
        val twinGuid = "00000000000001110000000000002020"
        val first =
            externalController(
                path = "/dev/input/event9",
                guid = twinGuid,
                controllerNumber = 2,
                name = "GameSir-Tegenaria Lite",
                stableId = "uniq/aaaa",
            )
        val second =
            externalController(
                path = "/dev/input/event11",
                guid = twinGuid,
                controllerNumber = 3,
                name = "GameSir-Tegenaria Lite",
                stableId = "uniq/bbbb",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), first, second),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = twinGuid,
                        manualExternalName = "GameSir-Tegenaria Lite",
                        manualExternalId = "uniq/bbbb",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event11",
                    sourceGuid = twinGuid,
                    sourceStableId = "uniq/bbbb",
                    extraPads =
                        listOf(
                            ExtraPadSlot(
                                slot = 2,
                                source = "/dev/input/event9",
                                sourceGuid = twinGuid,
                                sourceStableId = "uniq/aaaa",
                            ),
                        ),
                ),
            ),
            decision,
        )
    }

    @Test
    fun autoMirrorFollowsThePickedPadWhenTheFirmwareUntwinsIt() {
        // Picked while twinned (guid 2020:0111); now read from its own node under its real guid.
        val untwinned =
            externalController(
                path = "/dev/input/event11",
                guid = "000000000000301c0000000000002dc8",
                name = "8BitDo 8BitDo Ultimate 2C Wireless Controller",
                stableId = "uniq/aabbccdd01",
            )
        val otherTwin =
            externalController(
                path = "/dev/input/event9",
                guid = "00000000000001110000000000002020",
                controllerNumber = 3,
                name = "Microsoft X-Box 360 pad",
                stableId = "045e:028e/phys/usb-1.4.3/input0",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), otherTwin, untwinned),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "00000000000001110000000000002020",
                        manualExternalName = "8BitDo 8BitDo Ultimate 2C Wireless Controller",
                        manualExternalId = "uniq/aabbccdd01",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event11",
                    sourceGuid = "000000000000301c0000000000002dc8",
                    sourceStableId = "uniq/aabbccdd01",
                    extraPads =
                        listOf(
                            ExtraPadSlot(
                                slot = 2,
                                source = "/dev/input/event9",
                                sourceGuid = "00000000000001110000000000002020",
                                sourceStableId = "045e:028e/phys/usb-1.4.3/input0",
                            ),
                        ),
                ),
            ),
            decision,
        )
    }

    @Test
    fun autoMirrorFallsBackToGuidAndNameWhenThePickedIdIsNotListed() {
        // A pad with no serial, replugged into another port: its id moved, its guid and name did not.
        val pad =
            externalController(
                path = "/dev/input/event9",
                guid = "twin-guid",
                name = "GameSir-Tegenaria Lite",
                stableId = "3537:1094/phys/usb-1.4.2/input0",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), pad),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "twin-guid",
                        manualExternalName = "GameSir-Tegenaria Lite",
                        manualExternalId = "3537:1094/phys/usb-1.4.1/input0",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event9",
                    sourceGuid = "twin-guid",
                    sourceStableId = "3537:1094/phys/usb-1.4.2/input0",
                ),
            ),
            decision,
        )
    }

    @Test
    fun autoMirrorWaitsWhenOnlyADeviceSharingThePickedGuidIsPresent() {
        val sharedGuid = "00000000000030010000000000002022"
        val virtualMouse =
            externalController(
                path = "/dev/input/event9",
                guid = sharedGuid,
                name = "Retroid Pocket Virtual Mouse",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), virtualMouse),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = sharedGuid,
                        manualExternalName = "Nintendo Switch Pro Controller",
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorDropsARunningMirrorWhenThePickedExternalIsAbsent() {
        val virtualMouse = externalController(path = "/dev/input/event5", guid = "virtual-mouse")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), virtualMouse),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "real-pad",
                    ),
                runtime =
                    MirrorRuntimeState(
                        source = "/dev/input/event5",
                        target = "/dev/input/event2",
                        sourceGuid = "virtual-mouse",
                        targetGuid = "local-guid",
                    ),
                mirrorRunning = true,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorKeepsRunningOnThePickedExternal() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(guid = "real-pad")),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "real-pad",
                    ),
                runtime = runningRuntime().copy(sourceGuid = "real-pad"),
                mirrorRunning = true,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    // A pick saved without a name still matches its pad.
    @Test
    fun autoMirrorStillHonoursAPickSavedWithoutAName() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(guid = "real-pad")),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "real-pad",
                        manualExternalName = null,
                    ),
                mirrorRunning = false,
            )

        assertEquals(AutoMirrorDecision.Start(mirrorRequest(sourceGuid = "real-pad")), decision)
    }

    @Test
    fun autoMirrorWaitsWhileThePickedExternalIsAbsentInsteadOfFallingBack() {
        val virtualMouse = externalController(path = "/dev/input/event5", guid = "virtual-mouse")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), virtualMouse),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "real-pad",
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorWaitsWhenTheManualExternalPickIsTheInternalController() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController()),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "local-guid",
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorWaitsForExternalController() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController()),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorIgnoresDuplicateInternalControllerEventAsExternal() {
        val local = localController(controllerNumber = 1)
        val duplicateInternalEvent =
            externalController(
                path = "/dev/input/event8",
                guid = "odin-mode-secondary-node",
                controllerNumber = 1,
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, duplicateInternalEvent),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun autoMirrorStartsWithInternalTargetAndFirstExternalSource() {
        val firstExternal = externalController(path = "/dev/input/event9", guid = "first-external")
        val secondExternal = externalController(path = "/dev/input/event10", guid = "second-external")
        val local = localController(path = "/dev/input/event2", guid = "odin-internal")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, firstExternal, secondExternal),
                settings = MirrorSettings(selectL1Back = false, homeAsBack = true, selectR1Home = true),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event9",
                    target = "/dev/input/event2",
                    sourceGuid = "first-external",
                    targetGuid = "odin-internal",
                    homeAsBack = true,
                    selectR1Home = true,
                ),
            ),
            decision,
        )
    }

    @Test
    fun autoMirrorStartRequestCarriesSelectL1Back() {
        for (on in listOf(true, false)) {
            val decision =
                ResolveAutoMirrorDecisionUseCase()(
                    devices = listOf(localController(), externalController()),
                    settings = MirrorSettings(selectL1Back = on),
                    mirrorRunning = false,
                )

            assertEquals(on, (decision as AutoMirrorDecision.Start).request.selectL1Back)
        }
    }

    /**
     * The request carries the generation of the snapshot its flags came from, so the daemon is
     * started on a matching pair. Pairing old flags with a newer generation would have it
     * acknowledge a toggle it never received.
     */
    @Test
    fun autoMirrorStartRequestCarriesTheSnapshotsGeneration() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController()),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        virtualMouse = true,
                        configGeneration = 7L,
                    ),
                mirrorRunning = false,
            )

        val start = decision as AutoMirrorDecision.Start
        assertEquals(7L, start.request.configGeneration)
        assertTrue(start.request.virtualMouse)
    }

    @Test
    fun autoMirrorKeepsRunningWhenSelectedDevicesMatch() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings = restartableSettings(),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun autoMirrorRestartsADaemonLeftOverFromBeforeAnAppUpdate() {
        // Same pads, same nodes: only the daemon binary is stale. Without the restart, the fix the
        // update shipped would not run until the next dock.
        val runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4")
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings = restartableSettings(),
                runtime = runtime,
                mirrorRunning = true,
                runningBinaryCurrent = false,
            )

        assertEquals(AutoMirrorDecision.Restart::class, decision!!::class)
    }

    @Test
    fun autoMirrorWaitsOutTheThrottleBeforeRestartingAStaleDaemon() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings = restartableSettings(),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
                restartAllowed = false,
                runningBinaryCurrent = false,
            )

        assertEquals(AutoMirrorDecision.WaitingForRestartThrottle, decision)
    }

    @Test
    fun autoMirrorAlwaysPassesTheExternalsHideNode() {
        // Hiding the external is the default behaviour, not a toggle.
        val external =
            externalController(
                path = "/dev/input/event9",
                guid = "ext",
                hideNodePath = "/dev/input/event10",
            )
        val local = localController(path = "/dev/input/event2", guid = "odin")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, external),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertEquals(listOf("/dev/input/event10"), (decision as AutoMirrorDecision.Start).request.hideNodes)
    }

    @Test
    fun autoMirrorCarriesTheBuiltInPadsNintendoLayout() {
        val external = externalController(path = "/dev/input/event9", guid = "ext")
        val local = localController(path = "/dev/input/event2", guid = "odin").copy(nintendoLayout = true)

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, external),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertTrue((decision as AutoMirrorDecision.Start).request.nintendoLayout)
    }

    @Test
    fun autoMirrorHideNodesEmptyWhenExternalHasNoHideNode() {
        val external = externalController(path = "/dev/input/event9", guid = "ext", hideNodePath = null)
        val local = localController(path = "/dev/input/event2", guid = "odin")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, external),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false),
                mirrorRunning = false,
            )

        assertTrue((decision as AutoMirrorDecision.Start).request.hideNodes.isEmpty())
    }

    @Test
    fun autoMirrorPushesSettingsInsteadOfRestartingWhenOptionsChanged() {
        // The user toggled an option, so the settings have moved to a newer generation than the one
        // the running daemon reports. Same devices, still running: it needs the new config handed
        // to it, NOT a restart — a restart would release the grab and flash the pad visible.
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings =
                    restartableSettings().copy(
                        virtualMouse = true,
                        configGeneration = 5L,
                    ),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
                appliedGeneration = 4L,
            )

        assertEquals(AutoMirrorDecision.ApplyLiveSettings, decision)
    }

    @Test
    fun autoMirrorIsRunningOnceTheDaemonAcknowledgesTheGeneration() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings =
                    restartableSettings().copy(
                        configGeneration = 5L,
                    ),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
                appliedGeneration = 5L,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun autoMirrorLeavesADaemonAloneUntilItReportsAGeneration() {
        // A daemon that has not answered yet is not a stale one. Treating silence as staleness would
        // push settings at it on every tick of its startup window.
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = reconnectedControllers(),
                settings =
                    restartableSettings().copy(
                        virtualMouse = true,
                        configGeneration = 5L,
                    ),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
                appliedGeneration = null,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun autoMirrorRestartsWhenExternalControllerChanges() {
        val newExternal = externalController(path = "/dev/input/event12", guid = "new-external")
        val local = localController(path = "/dev/input/event4", guid = "local-guid")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(local, newExternal),
                settings = restartableSettings(),
                runtime = runningRuntime().copy(source = "/dev/input/event11", target = "/dev/input/event4"),
                mirrorRunning = true,
            )

        assertEquals(
            AutoMirrorDecision.Restart(
                mirrorRequest(
                    source = "/dev/input/event12",
                    target = "/dev/input/event4",
                    sourceGuid = "new-external",
                    targetGuid = "local-guid",
                    homeAsBack = true,
                    selectR1Home = true,
                ),
            ),
            decision,
        )
    }

    // -- favourite ---------------------------------------------------------------

    @Test
    fun emptyPlayerOneAutoPicksAPadNotReservedForControllerTwo() {
        val unlisted = externalController(path = "/dev/input/event9", stableId = "uniq/aa")
        val extra = externalController(path = "/dev/input/event11", controllerNumber = 3, stableId = "uniq/bb")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), unlisted, extra),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        controllerSlotIds = listOf("", "uniq/bb", "", ""),
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event9",
                    sourceStableId = "uniq/aa",
                    extraPads =
                        listOf(
                            ExtraPadSlot(
                                slot = 2,
                                source = "/dev/input/event11",
                                sourceGuid = "external-guid",
                                sourceStableId = "uniq/bb",
                            ),
                        ),
                ),
            ),
            decision,
        )
    }

    @Test
    fun assignedPlayerOneDoesNotFallBackToAnotherPad() {
        val other = externalController(path = "/dev/input/event9", stableId = "uniq/aa")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), other),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        controllerSlotIds = listOf("uniq/missing", "", "", ""),
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun favoriteIsMirroredOverTheFirstConnectedPadOfTheSameModel() {
        val first = externalController(path = "/dev/input/event9", stableId = "pad/uniq/aa")
        val favorite = externalController(path = "/dev/input/event11", controllerNumber = 3, stableId = "pad/uniq/bb")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), first, favorite),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        favoriteExternalId = "pad/uniq/bb",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event11",
                    sourceStableId = "pad/uniq/bb",
                    extraPads =
                        listOf(
                            ExtraPadSlot(
                                slot = 2,
                                source = "/dev/input/event9",
                                sourceGuid = "external-guid",
                                sourceStableId = "pad/uniq/aa",
                            ),
                        ),
                ),
            ),
            decision,
        )
    }

    @Test
    fun favoriteOutranksAManualPick() {
        val picked = externalController(path = "/dev/input/event9", guid = "picked", stableId = "a")
        val favorite = externalController(path = "/dev/input/event11", controllerNumber = 3, stableId = "b")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), picked, favorite),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        manualExternalGuid = "picked",
                        favoriteExternalId = "b",
                    ),
                mirrorRunning = false,
            )

        assertEquals(
            AutoMirrorDecision.Start(
                mirrorRequest(
                    source = "/dev/input/event11",
                    sourceStableId = "b",
                    extraPads =
                        listOf(
                            ExtraPadSlot(
                                slot = 2,
                                source = "/dev/input/event9",
                                sourceGuid = "picked",
                                sourceStableId = "a",
                            ),
                        ),
                ),
            ),
            decision,
        )
    }

    @Test
    fun anAbsentFavoriteIsWaitedForEvenWithAnotherPadConnected() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "other")),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        favoriteExternalId = "favorite",
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun aMirrorOfAnotherPadIsDroppedWhileTheFavoriteIsAway() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "other")),
                settings =
                    restartableSettings().copy(
                        controllerSlotIds = listOf("favorite", "", "", ""),
                        favoriteExternalId = "favorite",
                    ),
                mirrorRunning = true,
            )

        assertNull(decision)
    }

    @Test
    fun aRunningMirrorBecomesPlayersTwoToFourWhenTheOnlyPadIsReservedForControllerTwo() {
        val reserved = externalController(path = "/dev/input/event9", stableId = "uniq/bb")

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), reserved),
                settings = restartableSettings().copy(controllerSlotIds = listOf("", "uniq/bb", "", "")),
                runtime = runningRuntime(),
                mirrorRunning = true,
            )

        val request = (decision as AutoMirrorDecision.Restart).request
        assertEquals(false, request.playerOne)
        assertEquals("/dev/input/event2", request.target)
        assertEquals(listOf(2 to "/dev/input/event9"), request.extraPads.map { it.slot to it.source })
    }

    @Test
    fun playersTwoToFourStartWithoutControllerOne() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "uniq/bb")),
                settings = restartableSettings().copy(controllerSlotIds = listOf("uniq/aa", "uniq/bb", "", "")),
                mirrorRunning = false,
            )

        val request = (decision as AutoMirrorDecision.Start).request
        assertEquals(false, request.playerOne)
        assertEquals(listOf(2), request.extraPads.map { it.slot })
    }

    @Test
    fun playersTwoToFourPushANewConfigGeneration() {
        val two = externalController(path = "/dev/input/event9", guid = "g2", stableId = "uniq/bb")
        val settings =
            restartableSettings().copy(
                controllerSlotIds = listOf("uniq/aa", "uniq/bb", "", ""),
                configGeneration = 5L,
            )
        val runtime =
            MirrorRuntimeState(
                target = "/dev/input/event2",
                targetGuid = "local-guid",
                expectedRunning = true,
                startedExtraPads = listOf(ExtraPadSlot(2, "/dev/input/event9", "g2", "uniq/bb")),
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), two),
                settings = settings,
                runtime = runtime,
                mirrorRunning = true,
                appliedGeneration = 4L,
            )

        assertEquals(AutoMirrorDecision.ApplyLiveSettings, decision)
    }

    @Test
    fun aPadJoiningPlayersTwoToFourIsAddedWithoutARestart() {
        val two = externalController(path = "/dev/input/event9", guid = "g2", stableId = "uniq/bb")
        val three = externalController(path = "/dev/input/event10", guid = "g3", stableId = "uniq/cc")
        val settings = restartableSettings().copy(controllerSlotIds = listOf("uniq/aa", "uniq/bb", "uniq/cc", ""))
        val runtime =
            MirrorRuntimeState(
                target = "/dev/input/event2",
                targetGuid = "local-guid",
                expectedRunning = true,
                startedExtraPads = listOf(ExtraPadSlot(2, "/dev/input/event9", "g2", "uniq/bb")),
            )
        val resolve = ResolveAutoMirrorDecisionUseCase()

        assertEquals(
            AutoMirrorDecision.Running,
            resolve(listOf(localController(), two), settings, runtime, mirrorRunning = true),
        )
        val joined = resolve(listOf(localController(), two, three), settings, runtime, mirrorRunning = true)
        assertEquals(listOf(3), (joined as AutoMirrorDecision.AddExtraPads).joined.map { it.slot })
        assertEquals(listOf(2, 3), joined.all.map { it.slot })
    }

    @Test
    fun aPadJoiningARunningMirrorIsAddedWithoutARestart() {
        val playerOne = externalController(stableId = "uniq/aa")
        val two =
            externalController(
                path = "/dev/input/event10",
                guid = "g2",
                controllerNumber = 3,
                name = "Second Pad",
                stableId = "uniq/bb",
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), playerOne, two),
                settings = restartableSettings().copy(controllerSlotIds = listOf("uniq/aa", "uniq/bb", "", "")),
                runtime = runningRuntime(),
                mirrorRunning = true,
            )

        assertTrue(decision.toString(), decision is AutoMirrorDecision.AddExtraPads)
        assertEquals(listOf(2), (decision as AutoMirrorDecision.AddExtraPads).joined.map { it.slot })
    }

    @Test
    fun controllerOneArrivingRestartsPlayersTwoToFourWithPlayerOne() {
        val playerOne = externalController(stableId = "uniq/aa")
        val two =
            externalController(
                path = "/dev/input/event10",
                guid = "g2",
                controllerNumber = 3,
                name = "Second Pad",
                stableId = "uniq/bb",
            )
        val runtime =
            MirrorRuntimeState(
                target = "/dev/input/event2",
                expectedRunning = true,
                startedExtraPads = listOf(ExtraPadSlot(2, "/dev/input/event10", "g2", "uniq/bb")),
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), playerOne, two),
                settings = restartableSettings().copy(controllerSlotIds = listOf("uniq/aa", "uniq/bb", "", "")),
                runtime = runtime,
                mirrorRunning = true,
            )

        val request = (decision as AutoMirrorDecision.Restart).request
        assertEquals(true, request.playerOne)
        assertEquals("/dev/input/event9", request.source)
    }

    @Test
    fun theFavoriteAlreadyBeingMirroredKeepsRunning() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "favorite")),
                settings = restartableSettings().copy(favoriteExternalId = "favorite"),
                runtime = runningRuntime(),
                mirrorRunning = true,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun clearingTheFavoriteFallsBackToTheFirstConnectedPad() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "other")),
                settings = MirrorSettings(selectR1Home = false, selectL1Back = false, favoriteExternalId = null),
                mirrorRunning = false,
            )

        assertEquals(AutoMirrorDecision.Start(mirrorRequest(sourceStableId = "other")), decision)
    }

    @Test
    fun aFavoriteSavedWithItsModelSurvivesTheModeSwitch() {
        // Saved before ids dropped the model, while the pad was in Switch mode; it now reports X-input.
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices =
                    listOf(
                        localController(),
                        externalController(path = "/dev/input/event8", stableId = "uniq/other"),
                        externalController(stableId = "uniq/aabbccdd01"),
                    ),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        favoriteExternalId = "2dc8:301b/uniq/aabbccdd01",
                    ),
                mirrorRunning = false,
            )

        assertEquals(AutoMirrorDecision.Start(mirrorRequest(sourceStableId = "uniq/aabbccdd01")), decision)
    }

    @Test
    fun aFavoriteByUsbPortIsNotMatchedByASerialAlone() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(stableId = "1234:5678/phys/usb-1")),
                settings =
                    MirrorSettings(
                        selectR1Home = false,
                        selectL1Back = false,
                        favoriteExternalId = "abcd:ef01/phys/usb-1",
                    ),
                mirrorRunning = false,
            )

        assertNull(decision)
    }

    @Test
    fun aNodeToHideThatTheRunningMirrorWasNotGivenRestartsIt() {
        // The firmware twinned the pad after the mirror started: the new twin must be hidden too.
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(hideNodePath = "/dev/input/event12")),
                settings = restartableSettings(),
                runtime = runningRuntime(),
                mirrorRunning = true,
            )

        assertTrue(decision is AutoMirrorDecision.Restart)
        assertEquals(listOf("/dev/input/event12"), (decision as AutoMirrorDecision.Restart).request.hideNodes)
    }

    @Test
    fun extraPadDisconnectDoesNotRequireRestart() {
        val started =
            listOf(
                ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/p2"),
                ExtraPadSlot(slot = 3, source = "/dev/input/event11", sourceStableId = "uniq/p3"),
            )
        val assigned = listOf(ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/p2"))
        val devices =
            listOf(
                localController(),
                externalController(),
                externalController(path = "/dev/input/event10", stableId = "uniq/p2"),
            )
        assertTrue(extraPadsStable(assigned, started, devices))
    }

    @Test
    fun aJoinedExtraIsNotStableAndIsAddedWithoutRestart() {
        val started = listOf(ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/p2"))
        val assigned =
            listOf(
                ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/p2"),
                ExtraPadSlot(slot = 3, source = "/dev/input/event11", sourceStableId = "uniq/p3"),
            )
        val devices =
            listOf(
                localController(),
                externalController(),
                externalController(path = "/dev/input/event10", stableId = "uniq/p2"),
                externalController(path = "/dev/input/event11", controllerNumber = 3, stableId = "uniq/p3"),
            )
        assertFalse(extraPadsStable(assigned, started, devices))
        assertEquals(listOf(assigned[1]), joinedExtraPads(assigned, started, devices))
    }

    @Test
    fun aConnectedDockPadThatLosesOrChangesItsSlotNeedsARestart() {
        val had =
            ExtraPadSlot(
                slot = 2,
                source = "/dev/input/event10",
                sourceStableId = "uniq/p2",
                hideNodes = listOf("/dev/input/event12"),
            )
        val devices =
            listOf(
                localController(),
                externalController(),
                externalController(path = "/dev/input/event10", stableId = "uniq/p2"),
                externalController(path = "/dev/input/event11", controllerNumber = 3, stableId = "uniq/p3"),
            )
        val other = ExtraPadSlot(slot = 2, source = "/dev/input/event11", sourceStableId = "uniq/p3")
        val changes =
            mapOf(
                "unassigned" to emptyList(),
                "moved to another slot" to listOf(had.copy(slot = 3)),
                "replaced in its slot" to listOf(other.copy(hideNodes = had.hideNodes)),
                "other nodes to hide" to listOf(had.copy(hideNodes = emptyList())),
            )

        changes.forEach { (change, assigned) ->
            assertNull(change, joinedExtraPads(assigned, listOf(had), devices))
        }
    }

    @Test
    fun aRecycledEventPathIsNotTheSameExtraWithoutStableIdOrGuid() {
        val started = listOf(ExtraPadSlot(slot = 2, source = "/dev/input/event10"))
        val assigned =
            listOf(
                ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/new"),
            )
        val devices = listOf(externalController(path = "/dev/input/event10", stableId = "uniq/new"))
        assertFalse(extraPadsStable(assigned, started, devices))

        val byGuid = ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceGuid = "guid-a")
        val moved = ExtraPadSlot(slot = 2, source = "/dev/input/event12", sourceGuid = "guid-a")
        assertTrue(
            extraPadsStable(
                listOf(moved),
                listOf(byGuid),
                listOf(externalController(path = "/dev/input/event12", guid = "guid-a")),
            ),
        )
    }

    @Test
    fun theSameNodesToHideKeepTheMirrorRunning() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController(hideNodePath = "/dev/input/event12")),
                settings = restartableSettings(),
                runtime = runningRuntime().copy(startedHideNodes = listOf("/dev/input/event12")),
                mirrorRunning = true,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun aHiddenNodeNoLongerAskedForDoesNotRestartTheMirror() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(localController(), externalController()),
                settings = restartableSettings(),
                runtime = runningRuntime().copy(startedHideNodes = listOf("/dev/input/event12")),
                mirrorRunning = true,
            )

        assertEquals(AutoMirrorDecision.Running, decision)
    }

    @Test
    fun theDecisionsTheSupervisorLogsKeepTheirNames() {
        // The log prints toString(); a plain object would print its class, which R8 renames and merges.
        assertEquals("Running", AutoMirrorDecision.Running.toString())
        assertEquals("ApplyLiveSettings", AutoMirrorDecision.ApplyLiveSettings.toString())
        assertEquals("WaitingForRestartThrottle", AutoMirrorDecision.WaitingForRestartThrottle.toString())
    }

    @Test
    fun aRunningMirrorIsRestartedWhenEitherEndIsNoLongerTheSameNode() {
        val devices = listOf(externalController(), localController())
        val changed =
            listOf(
                runningRuntime().copy(sourceGuid = "other"),
                runningRuntime().copy(targetGuid = "other"),
                runningRuntime().copy(source = "/dev/input/event30"),
                runningRuntime().copy(target = "/dev/input/event30"),
            )
        for (runtime in changed) {
            val decision =
                ResolveAutoMirrorDecisionUseCase()(devices, restartableSettings(), runtime, mirrorRunning = true)
            assertTrue("$runtime gave $decision", decision is AutoMirrorDecision.Restart)
        }
        val same = ResolveAutoMirrorDecisionUseCase()(devices, restartableSettings(), runningRuntime(), true)
        assertEquals(AutoMirrorDecision.Running, same)
    }

    @Test
    fun anOlderDaemonIsRestartedEvenWhenAPadHasJoined() {
        val devices =
            listOf(
                externalController(stableId = "uniq/p1"),
                externalController("/dev/input/event10", "p2", 3, stableId = "uniq/p2"),
                localController(),
            )
        val settings = restartableSettings().copy(controllerSlotIds = listOf("uniq/p1", "uniq/p2", "", ""))

        fun decide(current: Boolean) =
            ResolveAutoMirrorDecisionUseCase()(
                devices,
                settings,
                runningRuntime(),
                mirrorRunning = true,
                runningBinaryCurrent = current,
            )

        assertTrue(decide(current = true) is AutoMirrorDecision.AddExtraPads)
        assertTrue(decide(current = false) is AutoMirrorDecision.Restart)
    }

    @Test
    fun aPadThatJoinedADaemonThatDiedIsStartedNotAdded() {
        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                twoPads(),
                restartableSettings().copy(controllerSlotIds = listOf("uniq/p1", "uniq/p2", "", "")),
                runningRuntime(),
                mirrorRunning = false,
            )

        assertEquals(
            listOf(2),
            (decision as AutoMirrorDecision.Start).request.extraPads.map { it.slot },
        )
    }

    @Test
    fun aConnectedPadMovedToAnotherSlotRestartsTheMirrorThoughPlayerOneIsTheSame() {
        val runtime =
            runningRuntime().copy(
                startedExtraPads =
                    listOf(ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "uniq/p2")),
            )

        val decision =
            ResolveAutoMirrorDecisionUseCase()(
                twoPads(),
                restartableSettings().copy(controllerSlotIds = listOf("uniq/p1", "", "uniq/p2", "")),
                runtime,
                mirrorRunning = true,
            )

        assertEquals(
            listOf(3),
            (decision as AutoMirrorDecision.Restart).request.extraPads.map { it.slot },
        )
    }

    private fun twoPads() =
        listOf(
            externalController(stableId = "uniq/p1"),
            externalController("/dev/input/event10", "p2", 3, stableId = "uniq/p2"),
            localController(),
        )

    private fun restartableSettings() = MirrorSettings(selectL1Back = false, homeAsBack = true, selectR1Home = true)

    private fun runningRuntime() =
        MirrorRuntimeState(
            source = "/dev/input/event9",
            target = "/dev/input/event2",
            sourceGuid = "external-guid",
            targetGuid = "local-guid",
            expectedRunning = true,
        )

    private fun reconnectedControllers() =
        listOf(
            externalController(path = "/dev/input/event11", guid = "external-guid"),
            localController(path = "/dev/input/event4", guid = "local-guid"),
        )

    private fun mirrorRequest(
        source: String = "/dev/input/event9",
        target: String = "/dev/input/event2",
        sourceGuid: String? = "external-guid",
        targetGuid: String? = "local-guid",
        homeAsBack: Boolean = false,
        selectR1Home: Boolean = false,
        virtualMouse: Boolean = false,
        extraPads: List<ExtraPadSlot> = emptyList(),
        sourceStableId: String? = null,
    ) = MirrorStartRequest(
        source = source,
        target = target,
        sourceGuid = sourceGuid,
        targetGuid = targetGuid,
        sourceStableId = sourceStableId,
        homeAsBack = homeAsBack,
        selectR1Home = selectR1Home,
        virtualMouse = virtualMouse,
        extraPads = extraPads,
    )

    private fun externalController(
        path: String = "/dev/input/event9",
        guid: String = "external-guid",
        controllerNumber: Int = 2,
        hideNodePath: String? = null,
        name: String = "External Controller",
        stableId: String? = null,
    ) = ControllerDevice(
        name = name,
        path = path,
        guid = guid,
        controllerNumber = controllerNumber,
        handlers = listOf("event${path.substringAfterLast("event")}"),
        hideNodePath = hideNodePath,
        stableId = stableId,
    )

    private fun localController(
        path: String = "/dev/input/event2",
        guid: String = "local-guid",
        controllerNumber: Int = 1,
    ) = ControllerDevice(
        name = "Odin Controller",
        path = path,
        guid = guid,
        controllerNumber = controllerNumber,
        handlers = listOf("event${path.substringAfterLast("event")}"),
        isInternal = true,
    )
}

private class FakeMirrorProcessRepository(
    private val running: Boolean = false,
    private val throwOnStop: Boolean = false,
) : MirrorProcessRepository {
    val startRequests = mutableListOf<MirrorStartRequest>()
    var stopCount = 0
    var isRunningCount = 0
    var clearProcessFilesCount = 0

    override fun start(request: MirrorStartRequest) {
        startRequests += request
    }

    override fun stop() {
        stopCount += 1
        if (throwOnStop) {
            error("Stop failed")
        }
    }

    override fun isRunning(): Boolean {
        isRunningCount += 1
        return running
    }

    override fun clearProcessFiles() {
        clearProcessFilesCount += 1
    }

    override fun healOrphanedHideNodes() = Unit

    override fun applyLiveSettings(
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping>,
    ): Boolean = true

    override fun appliedConfigGeneration(): Long? = null

    override fun beginCapture(
        kind: CaptureKind,
        player: Int,
    ): Boolean = true

    override fun endCapture(player: Int): Boolean = true

    override fun readCaptures(offset: Long): CaptureRead = CaptureRead(offset = offset)

    override fun clearCaptures() = Unit
}

internal class FakeMirrorSettingsRepository(
    initialState: MirrorSettings = MirrorSettings(),
) : MirrorSettingsRepository {
    var state = initialState
    var schemaSupported = true
    var masterUnsaveable = false
    var unsaveableOnceReset = false

    override fun isSchemaSupported() = schemaSupported

    override fun getSettings(): MirrorSettings = state

    override fun setHomeAsBackEnabled(enabled: Boolean) {
        state = state.copy(homeAsBack = enabled, configGeneration = state.configGeneration + 1)
    }

    override fun setSelectR1HomeEnabled(enabled: Boolean) {
        state = state.copy(selectR1Home = enabled, configGeneration = state.configGeneration + 1)
    }

    override fun setSelectL1BackEnabled(enabled: Boolean) {
        state = state.copy(selectL1Back = enabled, configGeneration = state.configGeneration + 1)
    }

    override fun setVirtualMouseEnabled(enabled: Boolean) {
        state = state.copy(virtualMouse = enabled, configGeneration = state.configGeneration + 1)
    }

    override fun bumpConfigGeneration() {
        state = state.copy(configGeneration = state.configGeneration + 1)
    }

    override fun setDockController(choice: com.odininputmirror.domain.model.DockController) {
        state = state.copy(dockController = choice)
    }

    override fun setManualInternalController(
        guid: String?,
        id: String?,
    ) {
        state = state.copy(manualInternalGuid = guid, manualInternalId = id)
    }

    override fun setManualExternalController(
        guid: String?,
        name: String?,
        id: String?,
    ) {
        state = state.copy(manualExternalGuid = guid, manualExternalName = name, manualExternalId = id)
    }

    override fun setControllerSlotIds(
        ids: List<String>,
        names: List<String>?,
    ) {
        state = state.copy(controllerSlotIds = ids, controllerSlotNames = names ?: state.controllerSlotNames)
    }

    override fun setMasterEnabled(enabled: Boolean) {
        state = state.copy(masterEnabled = enabled)
        check(!masterUnsaveable) { "not saved" }
    }

    override fun setBluetoothReconnectEnabled(enabled: Boolean) {
        state = state.copy(bluetoothReconnect = enabled)
    }

    override fun setConnectDebounceMs(ms: Long) {
        state = state.copy(connectDebounceMs = ms)
    }

    override fun setDisconnectDebounceMs(ms: Long) {
        state = state.copy(disconnectDebounceMs = ms)
    }

    override fun setHookPackageNames(packages: List<String>) {
        state = state.copy(hookPackageNames = packages)
    }

    override fun setAutoCloseAppNames(packages: List<String>) {
        state = state.copy(autoCloseAppNames = packages)
    }

    override fun setSystemExtrasEnabled(enabled: Boolean) {
        state = state.copy(systemExtrasEnabled = enabled)
    }

    override fun setEnabledSystemExtraIds(ids: List<String>) {
        state = state.copy(enabledSystemExtraIds = ids)
    }

    override fun setSystemExtraChoices(choices: Map<String, String>) {
        state = state.copy(systemExtraChoices = choices)
    }

    override fun setSystemExtraNumbers(numbers: Map<String, Int>) {
        state = state.copy(systemExtraNumbers = numbers)
    }

    override fun setSetupCompleted(completed: Boolean) {
        state = state.copy(setupCompleted = completed)
    }

    override fun resetToDefaults() {
        state = MirrorSettings(masterEnabled = false)
        if (unsaveableOnceReset) masterUnsaveable = true
    }
}

private class FakeDockStateRepository(
    private val docked: Boolean = false,
) : DockStateRepository {
    override fun isDockActive(): Boolean = docked
}
