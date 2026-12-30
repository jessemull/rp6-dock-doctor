package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MappingKeyTest {
    @Test
    fun aPadIdIsAddedToAndTakenOffTheModel() {
        val model = MappingKey.of(0x2dc8, 0x301b)

        val pad = model.withPad("abc")

        assertEquals("2dc8:301b/abc", pad.value)
        assertEquals(model, pad.model())
        assertEquals(model, pad.withPad(null))
        assertEquals("2dc8:301b/other", pad.withPad("other").value)
    }
}
