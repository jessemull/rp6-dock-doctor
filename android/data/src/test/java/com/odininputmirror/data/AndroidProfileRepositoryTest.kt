package com.odininputmirror.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.SdlMapping
import com.odininputmirror.domain.profile.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The repository over an in-memory SharedPreferences, so what one instance writes is what the next
 * reads: the same thing an app restart does.
 */
class AndroidProfileRepositoryTest {
    private val key = MappingKey("2dc8:3106")
    private val other = MappingKey("057e:2009")
    private val usb = Layout(setOf(0x130, 0x131), setOf(0, 1))
    private val prefs = MemorySharedPreferences()

    private fun repository() = AndroidProfileRepository(FakeContext(prefs))

    @Test
    fun remapsAndProfilesPersistAcrossAReload() {
        repository().apply {
            saveUser(key, UserProfile(SdlMapping.parseFields(listOf("a:b1", "b:b0")), usb))
            saveRemaps(key, Remaps().with(GamepadRole.X, RoleTarget(GamepadRole.Y)))
        }
        val reloaded = repository()
        assertEquals(
            "a:b1,b:b0",
            reloaded
                .users(key)
                .single()
                .mapping
                .format(),
        )
        assertEquals(usb, reloaded.users(key).single().fingerprint)
        assertEquals(RoleTarget(GamepadRole.Y), reloaded.remaps(key).targetOf(GamepadRole.X))
    }

    @Test
    fun resetToDefaultClearsTheProfileAndTheRemaps() {
        // What MirrorViewModel.resetToDefault does, in the same order.
        val repo = repository()
        repo.saveUser(key, UserProfile(SdlMapping.parseFields(listOf("a:b1")), usb))
        repo.saveRemaps(key, Remaps.swapFaceButtons())

        repo.clearUsers(key)
        repo.saveRemaps(key, Remaps())

        val reloaded = repository()
        assertTrue(reloaded.users(key).isEmpty())
        assertTrue(reloaded.remaps(key).isEmpty)
    }

    @Test
    fun aCorruptStoredRecordReadsAsDefaultAndCanBeOverwritten() {
        prefs.values["${KEY_PROFILE_PREFIX}${key.value}"] = "\u0000garbage\tuser\t\t"
        val repo = repository()
        assertTrue(repo.users(key).isEmpty())
        assertTrue(repo.remaps(key).isEmpty)
        repo.saveRemaps(key, Remaps.dpadAsLeftStick())
        assertEquals(Remaps.dpadAsLeftStick(), repository().remaps(key))
    }

    @Test
    fun aPadInheritsTheOlderModelWideRecordUntilItSavesItsOwn() {
        val pad = key.withPad("uniq/aa")
        val twin = key.withPad("uniq/bb")
        repository().saveRemaps(key, Remaps.swapFaceButtons())
        val repo = repository()
        assertEquals(Remaps.swapFaceButtons(), repo.remaps(pad))
        assertEquals(Remaps.swapFaceButtons(), repo.remaps(twin))
        repo.saveRemaps(pad, Remaps.dpadAsLeftStick())
        assertEquals(Remaps.dpadAsLeftStick(), repository().remaps(pad))
        assertEquals(Remaps.swapFaceButtons(), repository().remaps(twin))
    }

    @Test
    fun aRecordFromANewerVersionIsNotOverwritten() {
        val stored = "v2\nsomething newer"
        prefs.values["${KEY_PROFILE_PREFIX}${key.value}"] = stored

        assertFalse(repository().saveRemaps(key, Remaps.dpadAsLeftStick()))
        assertFalse(repository().clearUsers(key))

        assertEquals(stored, prefs.values["${KEY_PROFILE_PREFIX}${key.value}"])
    }

    @Test
    fun aNewerModelWideRecordDoesNotStopAPadSavingItsOwn() {
        val stored = "v2\nsomething newer"
        prefs.values["${KEY_PROFILE_PREFIX}${key.value}"] = stored
        val pad = key.withPad("uniq/aa")

        assertTrue(repository().saveRemaps(pad, Remaps.dpadAsLeftStick()))

        assertEquals(Remaps.dpadAsLeftStick(), repository().remaps(pad))
        assertEquals(stored, prefs.values["${KEY_PROFILE_PREFIX}${key.value}"])
    }

    @Test
    fun controllersDoNotShareRecords() {
        val repo = repository()
        repo.saveRemaps(key, Remaps.swapFaceButtons())
        assertTrue(repo.remaps(other).isEmpty)
        repo.clearUsers(other)
        assertEquals(Remaps.swapFaceButtons(), repo.remaps(key))
    }

    private class FakeContext(
        private val prefs: SharedPreferences,
    ) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(
            name: String?,
            mode: Int,
        ): SharedPreferences = prefs
    }
}
