package com.odininputmirror.data

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MappingRepository
import com.odininputmirror.domain.repository.ProfileRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockPadProfilesTest {
    private val key = MappingKey("2dc8:3106")
    private val identity = ControllerIdentity(3, 0x2dc8, 0x3106, 0x0110, "8BitDo Ultimate")
    private val builtIn = odinFallbackTraits()
    private val real =
        Layout(setOf(0x130, 0x131, 0x133, 0x134, 0x136, 0x137, 0x13a, 0x13b), setOf(0x00, 0x01, 0x10, 0x11))
    private val dbLine = "03000000c82d00000631000010010000,8BitDo Ultimate,a:b1,b:b0,platform:Linux,"

    private class Devices(
        val target: TargetTraits,
        val read: Layout,
        val real: Layout,
        val identity: ControllerIdentity,
        val passesThrough: Boolean,
    ) : InputDeviceRepository {
        override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

        override fun targetTraits() = target

        override fun twinPassesCodesThrough() = passesThrough

        override fun sourceTraits(key: MappingKey) = TargetTraits(real.keys, real.axes)

        override fun identity(key: MappingKey) = identity

        override fun readNodeLayout(path: String) = read
    }

    private class Profiles(
        var remaps: Remaps = Remaps(),
    ) : ProfileRepository {
        override fun users(key: MappingKey) = emptyList<UserProfile>()

        override fun saveUser(
            key: MappingKey,
            profile: UserProfile,
        ) = Unit

        override fun clearUsers(key: MappingKey) = Unit

        override fun remaps(key: MappingKey) = remaps

        override fun saveRemaps(
            key: MappingKey,
            remaps: Remaps,
        ) {
            this.remaps = remaps
        }

        override fun isMigrated(key: MappingKey) = true

        override fun markMigrated(
            key: MappingKey,
            lost: Int,
        ) = Unit

        override fun migrationLost(key: MappingKey) = 0
    }

    private object NoLegacy : MappingRepository {
        override fun get(key: MappingKey) = ControllerMapping()

        override fun clear(key: MappingKey) = Unit

        override fun isSeeded(key: MappingKey) = false
    }

    private fun profiles(
        read: Layout,
        store: Profiles = Profiles(),
        lines: List<String> = listOf(dbLine),
        passesThrough: Boolean = false,
    ) = ControllerProfiles(
        { lines.asSequence() },
        Devices(builtIn, read, real, identity, passesThrough),
        store,
        NoLegacy,
    )

    @Test
    fun aDockPadGetsTheSameDatabaseProfile() {
        val bindings = profiles(read = real).dockPadBindingsFor(key, "/dev/input/event9").bindings.toSet()
        assertEquals(
            setOf(
                Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                Binding(ControlRef.button(0x130), ControlRef.button(0x131)),
            ),
            bindings,
        )
    }

    @Test
    fun aDockPadFedTheFirmwareTwinIsAlreadyTranslated() {
        val subject = profiles(read = Layout(builtIn.keys, builtIn.axes))
        assertTrue(subject.dockPadBindingsFor(key, "/dev/input/event9").isEmpty)
        assertEquals(ProfileSource.Firmware, subject.lastSource(key))
    }

    @Test
    fun aDockPadFedATwinThatPassesCodesThroughGetsTheDatabaseProfile() {
        val subject = profiles(read = Layout(builtIn.keys, builtIn.axes), passesThrough = true)
        assertEquals(
            setOf(
                Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                Binding(ControlRef.button(0x130), ControlRef.button(0x131)),
            ),
            subject.dockPadBindingsFor(key, "/dev/input/event9").bindings.toSet(),
        )
        assertEquals(ProfileSource.Database("8BitDo Ultimate"), subject.lastSource(key))
    }

    @Test
    fun aDockPadRemapLandsOnTheDockPadLayout() {
        val store = Profiles(Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.LEFTTRIGGER))))
        val bindings = profiles(read = real, store = store, lines = emptyList()).dockPadBindingsFor(key, "x").bindings
        assertTrue(bindings.contains(Binding(ControlRef.button(0x130), ControlRef.half(0x0a, 1))))
    }
}
