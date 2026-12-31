package com.odininputmirror.data

import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileCodecEdgeCasesTest {
    @Test
    fun aCorruptLineCostsOnlyThatFact() {
        val text =
            listOf(
                "v1",
                "user\ta:b1\t130,zz\t0,1", // unreadable keys
                "user\tb:b0\t130,131\t0,1",
                "remap\ta\tnot-a-role\t0",
                "remap\tx\ty\tdown",
                "remap\tdpup\tlefty\t-1",
                "remap\tb", // truncated
                "something new\t1",
            ).joinToString("\n")
        val record = ProfileCodec.decode(text)
        assertEquals(listOf(Layout(setOf(0x130, 0x131), setOf(0, 1))), record.users.map { it.fingerprint })
        assertEquals(
            "b:b0",
            record.users
                .single()
                .mapping
                .format(),
        )
        assertEquals(Remaps(mapOf(GamepadRole.DPUP to RoleTarget(GamepadRole.LEFTY, -1))), record.remaps)
    }

    @Test
    fun outOfRangeNumbersAreClampedNotTrusted() {
        val record = ProfileCodec.decode("v1\nremap\tdpup\tlefty\t-7")
        assertEquals(RoleTarget(GamepadRole.LEFTY, -1), record.remaps.targetOf(GamepadRole.DPUP))
    }

    @Test
    fun anUnknownOrMissingHeaderFallsBackToDefault() {
        val body = "\nremap\ta\tb\t0"
        assertEquals(ProfileRecord(writable = false), ProfileCodec.decode("v2$body"))
        for (header in listOf("", "V1", " v1")) {
            assertEquals("header '$header'", ProfileRecord(), ProfileCodec.decode(header + body))
        }
        assertEquals(ProfileRecord(), ProfileCodec.decode(""))
    }

    @Test
    fun aProfileWithEmptyCapabilitiesRoundTrips() {
        val record = ProfileRecord(users = listOf(UserProfile(SdlMapping(emptyMap()), Layout(emptySet(), emptySet()))))
        assertEquals(record, ProfileCodec.decode(ProfileCodec.encode(record)))
    }

    @Test
    fun aRemapOntoARearButtonRoundTrips() {
        val record = ProfileRecord(remaps = Remaps(map = mapOf(GamepadRole.A to RoleTarget(GamepadRole.M1))))

        assertEquals(record, ProfileCodec.decode(ProfileCodec.encode(record)))
    }

    @Test
    fun everyRemapTargetKindRoundTrips() {
        var remaps = Remaps.swapFaceButtons()
        Remaps.dpadAsLeftStick().map.forEach { (role, target) -> remaps = remaps.with(role, target) }
        remaps = remaps.with(GamepadRole.LEFTTRIGGER, RoleTarget(GamepadRole.RIGHTX, 1))
        val record = ProfileRecord(remaps = remaps)
        assertEquals(record, ProfileCodec.decode(ProfileCodec.encode(record)))
    }

    @Test
    fun aLineWithMissingExtraOrUnreadableFieldsIsSkipped() {
        for (line in listOf(
            "user\ta:b1\t130",
            "user\ta:b1\t130\tzz",
            "remap\tnot-a-role\ta\t0",
            "half\tlefty\t1",
            "user\ta:b1\t130\t0,1\textra",
            "remap\tb\ta\t0\textra",
            "half\tlefty\t1\ta\t0\textra",
            "",
        )) {
            val record = ProfileCodec.decode("v1\n$line\nremap\ta\tb\t0")
            assertEquals("line '$line'", emptyList<UserProfile>(), record.users)
            assertEquals("line '$line'", Remaps(mapOf(GamepadRole.A to RoleTarget(GamepadRole.B))), record.remaps)
        }
    }
}
