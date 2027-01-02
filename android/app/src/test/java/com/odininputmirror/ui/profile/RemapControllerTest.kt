package com.odininputmirror.ui.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemapControllerTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val key = MappingKey("2dc8:3106")
    private val profiles = FakeProfiles()
    private val settings = FakeSettings()
    private val bumpsWhenSaved = mutableListOf<Int>()
    private val controller =
        RemapController(
            profiles,
            FakeDevices(),
            settings,
            scope,
            ioDispatcher = dispatcher,
            onSaved = { bumpsWhenSaved += settings.bumps },
        )

    @Before
    fun installMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun openAndAwait() {
        controller.open("Pad", key)
        awaitUntil { controller.state.value.open }
    }

    @Test
    fun aDockPadOffersTheRearButtons() {
        controller.open("Pad", key, player = 2)
        awaitUntil { controller.state.value.open }
        assertTrue(RoleTarget(GamepadRole.M1) in controller.state.value.choices)
    }

    @Test
    fun aReloadForAControllerLeftMeanwhileChangesNothing() {
        openAndAwait()
        profiles.stored = Remaps.swapFaceButtons()
        controller.reload()
        controller.close()
        scheduler.advanceUntilIdle()

        assertEquals(Remaps(), controller.state.value.remaps)
    }

    @Test
    fun pickSetsRemap() {
        openAndAwait()
        controller.startPicking(GamepadRole.A)
        controller.pick(RoleTarget(GamepadRole.B))
        assertEquals(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B)), controller.state.value.remaps.map)
    }

    @Test
    fun aRefusedSaveShowsTheStoredRemapsAndSaysSo() {
        var refusals = 0
        profiles.refuse = true
        val refused =
            RemapController(profiles, FakeDevices(), settings, scope, ioDispatcher = dispatcher) { refusals++ }
        refused.open("Pad", key)
        awaitUntil { refused.state.value.open }

        refused.startPicking(GamepadRole.A)
        refused.pick(RoleTarget(GamepadRole.B))
        awaitUntil { refusals == 1 }

        assertEquals(Remaps(), refused.state.value.remaps)
        assertEquals(0, settings.bumps)
    }

    @Test
    fun aPickIsSavedRightAwaySoTheMirrorUsesIt() {
        openAndAwait()
        controller.startPicking(GamepadRole.A)
        controller.pick(RoleTarget(GamepadRole.B))
        awaitUntil { settings.bumps == 1 }
        assertEquals(RoleTarget(GamepadRole.B), profiles.remaps(key).targetOf(GamepadRole.A))
        assertEquals("told once, after the new generation is stored", listOf(1), bumpsWhenSaved)
    }

    @Test
    fun presetReplacesAllAndResetClears() {
        openAndAwait()
        controller.startPicking(GamepadRole.START)
        controller.pick(RoleTarget(GamepadRole.BACK))
        controller.applyPreset(Remaps.swapFaceButtons())
        assertEquals(Remaps.swapFaceButtons(), controller.state.value.remaps)
        controller.reset()
        assertTrue(controller.state.value.remaps.isEmpty)
    }

    @Test
    fun saveBumpsGenerationOnlyWhenChanged() {
        openAndAwait()
        controller.close()
        scheduler.advanceUntilIdle()
        assertEquals(0, settings.bumps)
        openAndAwait()
        controller.applyPreset(Remaps.dpadAsLeftStick())
        controller.close()
        awaitUntil { settings.bumps == 1 }
        assertEquals(Remaps.dpadAsLeftStick(), profiles.remaps(key))
    }

    @Test
    fun clearingOneRowKeepsTheOtherRemapsAndSavesThem() {
        openAndAwait()
        controller.applyPreset(Remaps.swapFaceButtons())
        awaitUntil { settings.bumps == 1 }
        controller.clear(GamepadRole.A)
        awaitUntil { settings.bumps == 2 }
        assertEquals(setOf(GamepadRole.B, GamepadRole.X, GamepadRole.Y), profiles.stored.map.keys)
        assertEquals(RoleTarget(GamepadRole.A), profiles.stored.targetOf(GamepadRole.A))
    }

    @Test
    fun aPresetReplacesRemapsSavedBeforeTheScreenOpened() {
        profiles.stored = Remaps().with(GamepadRole.START, RoleTarget(GamepadRole.BACK))
        openAndAwait()
        assertEquals(profiles.stored, controller.state.value.remaps)
        controller.applyPreset(Remaps.dpadAsLeftStick())
        awaitUntil { settings.bumps == 1 }
        assertEquals(Remaps.dpadAsLeftStick(), profiles.stored)
    }

    @Test
    fun reloadAfterAnOutsideResetShowsDefaultsAndWritesNothing() {
        profiles.stored = Remaps.swapFaceButtons()
        openAndAwait()
        profiles.stored = Remaps() // reset to default, done by the view model
        controller.reload()
        awaitUntil { controller.state.value.remaps.isEmpty }
        controller.close()
        scheduler.advanceUntilIdle()
        assertEquals(0, settings.bumps)
        assertTrue(profiles.stored.isEmpty)
    }

    @Test
    fun pickingAStickDirectionSavesItOnItsOwn() {
        openAndAwait()
        val up = RoleTarget(GamepadRole.LEFTY, -1)
        controller.startPicking(up)
        assertEquals(up, controller.state.value.picking)
        controller.pick(RoleTarget(GamepadRole.A))
        awaitUntil { settings.bumps == 1 }
        assertEquals(RoleTarget(GamepadRole.A), profiles.stored.targetOf(up))
        assertTrue(profiles.stored.map.isEmpty())
    }

    @Test
    fun clearingAStickPressClearsEveryDirectionOfThatStickOnly() {
        profiles.stored =
            Remaps()
                .with(GamepadRole.LEFTSTICK, RoleTarget(GamepadRole.A))
                .with(RoleTarget(GamepadRole.LEFTX, 1), RoleTarget(GamepadRole.B))
                .with(RoleTarget(GamepadRole.RIGHTY, -1), RoleTarget(GamepadRole.X))
        openAndAwait()
        controller.clear(GamepadRole.LEFTSTICK)
        awaitUntil { settings.bumps == 1 }
        assertEquals(Remaps().with(RoleTarget(GamepadRole.RIGHTY, -1), RoleTarget(GamepadRole.X)), profiles.stored)
    }

    @Test
    fun pickingItselfOnARowWithNoRemapWritesNothing() {
        openAndAwait()
        controller.startPicking(GamepadRole.A)
        controller.pick(RoleTarget(GamepadRole.A))
        scheduler.advanceUntilIdle()
        assertEquals(0, settings.bumps)
        assertEquals(null, controller.state.value.picking)
    }

    @Test
    fun anUnreadableTargetShowsTheBlockerAndNoRows() {
        val blocked =
            RemapController(
                profiles,
                FakeDevices(traits = null),
                settings,
                scope,
                ioDispatcher = dispatcher,
            )
        blocked.open("Pad", key)
        awaitUntil { blocked.state.value.open }
        assertTrue(blocked.state.value.blocker != null)
        assertTrue(
            blocked.state.value.rows
                .isEmpty(),
        )
    }

    @Test
    fun closingBeforeTheNextPadIsReadKeepsItsRemaps() {
        profiles.stored = Remaps.swapFaceButtons()
        openAndAwait()
        controller.close()
        controller.open("Other pad", MappingKey("045e:02e0"))
        controller.close()
        scheduler.advanceUntilIdle()
        assertEquals(0, settings.bumps)
        assertEquals(Remaps.swapFaceButtons(), profiles.stored)
    }

    @Test
    fun closingAnUnreadablePadAfterOneWithRemapsWritesNothing() {
        profiles.stored = Remaps.swapFaceButtons()
        var traits: TargetTraits? = odinFallbackTraits()
        val devices =
            object : InputDeviceRepository {
                override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

                override fun targetTraits() = traits
            }
        val editor = RemapController(profiles, devices, settings, scope, ioDispatcher = dispatcher)
        editor.open("Pad", key)
        awaitUntil { editor.state.value.open }
        editor.close()
        traits = null
        editor.open("Other pad", MappingKey("045e:02e0"))
        awaitUntil { editor.state.value.blocker != null }
        editor.close()
        scheduler.advanceUntilIdle()
        assertEquals(0, settings.bumps)
        assertEquals(Remaps.swapFaceButtons(), profiles.stored)
    }

    private fun awaitUntil(condition: () -> Boolean) {
        repeat(2_000) {
            scheduler.runCurrent()
            if (condition()) return
            scheduler.advanceTimeBy(5)
        }
        throw AssertionError("condition never held")
    }

    private class FakeDevices(
        private val traits: TargetTraits? = odinFallbackTraits(),
    ) : InputDeviceRepository {
        override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

        override fun targetTraits() = traits

        override fun dockPadTraits() = DOCK_PAD_TRAITS.copy(rearKeys = true)
    }

    private class FakeProfiles : ProfileRepository {
        @Volatile var stored = Remaps()

        @Volatile var refuse = false

        override fun users(key: MappingKey) = emptyList<UserProfile>()

        override fun saveUser(
            key: MappingKey,
            profile: UserProfile,
        ) = true

        override fun clearUsers(key: MappingKey) = true

        override fun remaps(key: MappingKey) = stored

        override fun saveRemaps(
            key: MappingKey,
            remaps: Remaps,
        ): Boolean {
            if (refuse) return false
            stored = remaps
            return true
        }
    }
}
