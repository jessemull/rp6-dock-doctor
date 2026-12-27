package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidMappingRepositoryTest {
    private val prefs = MemorySharedPreferences()
    private val model = MappingKey("2dc8:3106")
    private val pad = model.withPad("uniq/aa")
    private val mapping =
        ControllerMapping(listOf(Binding(ControlRef.button(0x130), ControlRef.button(0x131))))

    @Test
    fun aPadKeyInheritsTheModelWideMapping() {
        prefs.edit().putString("$KEY_MAPPING_PREFIX${model.value}", mapping.serialize()).apply()

        assertEquals(mapping, AndroidMappingRepository(prefs).get(pad))
    }

    @Test
    fun aPadKeyPrefersItsOwnMapping() {
        val own = ControllerMapping(listOf(Binding(ControlRef.button(0x131), ControlRef.button(0x130))))
        prefs.edit().putString("$KEY_MAPPING_PREFIX${model.value}", mapping.serialize()).apply()
        prefs.edit().putString("$KEY_MAPPING_PREFIX${pad.value}", own.serialize()).apply()

        assertEquals(own, AndroidMappingRepository(prefs).get(pad))
    }

    @Test
    fun clearRemovesTheMappingAndTheSeededFlag() {
        prefs
            .edit()
            .putString("$KEY_MAPPING_PREFIX${pad.value}", mapping.serialize())
            .putBoolean("${KEY_MAPPING_PREFIX}seeded_${pad.value}", true)
            .apply()
        val repo = AndroidMappingRepository(prefs)
        assertTrue(repo.isSeeded(pad))

        repo.clear(pad)

        assertTrue(repo.get(pad).isEmpty)
        assertFalse(repo.isSeeded(pad))
        assertFalse(prefs.contains("$KEY_MAPPING_PREFIX${pad.value}"))
        assertFalse(prefs.contains("${KEY_MAPPING_PREFIX}seeded_${pad.value}"))
    }

    @Test
    fun aPadInheritsTheModelWideSeededFlag() {
        prefs.edit().putBoolean("${KEY_MAPPING_PREFIX}seeded_${model.value}", true).apply()

        assertTrue(AndroidMappingRepository(prefs).isSeeded(pad))
    }
}
