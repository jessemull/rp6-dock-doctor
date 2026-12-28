package com.odininputmirror.data

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.TargetTraits
import com.odininputmirror.domain.profile.ControllerIdentity
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.ProfileRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerProfilesTest {
    private val key = MappingKey("2dc8:3106")
    private val identity = ControllerIdentity(3, 0x2dc8, 0x3106, 0x0110, "8BitDo Ultimate")
    private val target = odinFallbackTraits()
    private val targetLayout = Layout(target.keys, target.axes)
    private val real =
        Layout(setOf(0x130, 0x131, 0x133, 0x134, 0x136, 0x137, 0x13a, 0x13b), setOf(0x00, 0x01, 0x10, 0x11))
    private val dbLine = "03000000c82d00000631000010010000,8BitDo Ultimate,a:b1,b:b0,platform:Linux,"

    private class FakeDevices(
        var target: TargetTraits?,
        var read: Layout?,
        var real: Layout?,
        val identity: ControllerIdentity?,
        val passesThrough: Boolean = false,
    ) : InputDeviceRepository {
        override fun getConnectedControllers(): List<ControllerDevice> = emptyList()

        override fun targetTraits() = target

        override fun twinPassesCodesThrough() = passesThrough

        override fun sourceTraits(key: MappingKey) = real?.let { TargetTraits(it.keys, it.axes) }

        override fun identity(key: MappingKey) = identity

        override fun readNodeLayout(path: String) = read
    }

    private class FakeProfiles : ProfileRepository {
        val users = mutableMapOf<MappingKey, List<UserProfile>>()
        val remaps = mutableMapOf<MappingKey, Remaps>()

        override fun users(key: MappingKey) = users[key].orEmpty()

        override fun saveUser(
            key: MappingKey,
            profile: UserProfile,
        ): Boolean {
            users[key] = users[key].orEmpty().filter { it.fingerprint != profile.fingerprint } + profile
            return true
        }

        override fun clearUsers(key: MappingKey): Boolean {
            users.remove(key)
            return true
        }

        override fun remaps(key: MappingKey) = remaps[key] ?: Remaps()

        override fun saveRemaps(
            key: MappingKey,
            remaps: Remaps,
        ): Boolean {
            this.remaps[key] = remaps
            return true
        }
    }

    private fun profiles(
        devices: FakeDevices,
        store: FakeProfiles = FakeProfiles(),
        lines: List<String> = listOf(dbLine),
    ) = ControllerProfiles({ lines.asSequence() }, devices, store)

    @Test
    fun databaseProfileOnTheRealLayout() {
        val subject = profiles(FakeDevices(target, read = real, real = real, identity = identity))
        val bindings = subject.bindingsFor(key, "/dev/input/event9").bindings.toSet()
        assertEquals(
            setOf(
                Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                Binding(ControlRef.button(0x130), ControlRef.button(0x131)),
            ),
            bindings,
        )
        assertEquals(ProfileSource.Database("8BitDo Ultimate"), subject.lastSource(key))
    }

    @Test
    fun aTwinThatPassesCodesThroughGetsTheDatabaseProfileCountedOverTheRealPad() {
        val subject = profiles(FakeDevices(target, targetLayout, real, identity, passesThrough = true))
        assertEquals(
            setOf(
                Binding(ControlRef.button(0x131), ControlRef.button(0x130)),
                Binding(ControlRef.button(0x130), ControlRef.button(0x131)),
            ),
            subject.bindingsFor(key, "/dev/input/event9").bindings.toSet(),
        )
        assertEquals(ProfileSource.Database("8BitDo Ultimate"), subject.lastSource(key))
    }

    @Test
    fun noReadableTargetForwardsUntouched() {
        val subject = profiles(FakeDevices(null, read = real, real = real, identity = identity))
        assertTrue(subject.bindingsFor(key, "/dev/input/event9").isEmpty)
        assertNull(subject.lastSource(key))
    }

    @Test
    fun remapsApplyToRolesTheProfileDoesNotName() {
        val store = FakeProfiles().apply { saveRemaps(key, Remaps.swapFaceButtons()) }
        val subject =
            profiles(FakeDevices(target, read = real, real = real, identity = identity), store, lines = emptyList())
        val byTarget = subject.bindingsFor(key, "/x").bindings.associate { it.target to it.source }
        assertEquals(ControlRef.button(0x133), byTarget[ControlRef.button(0x134)])
        assertEquals(ProfileSource.Unknown, subject.lastSource(key))
    }

    @Test
    fun forgetResolvedDropsTheLastPushedProfile() {
        val subject = profiles(FakeDevices(target, read = real, real = real, identity = identity))
        subject.bindingsFor(key, "/dev/input/event9")

        subject.forgetResolved()

        assertNull(subject.lastProfile(key))
        assertNull(subject.lastSource(key))
    }
}
