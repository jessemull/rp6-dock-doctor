package com.odininputmirror.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandheldProfilesTest {
    @Test
    fun onlyTheRetroidPocket6HasRearButtons() {
        assertTrue(hasRearKeys("Retroid Pocket 6"))
        for (model in listOf("Retroid Pocket 5", "Odin2", "")) {
            assertFalse(model, hasRearKeys(model))
        }
    }
}
