package com.odininputmirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LogMaskingTest {
    @Test
    fun twoPadsFromOneMakerKeepSeparateTokens() {
        val first = maskUniqIds("uniq/e4:17:d8:00:00:01")
        val second = maskUniqIds("uniq/e4:17:d8:00:00:02")
        assertNotEquals(first, second)
        assertFalse(first.contains("e4:17"))
    }

    @Test
    fun theTokenIsAShortHashOfTheLowercasedValueAndIsNotHashedAgain() {
        val masked = maskUniqIds("source uniq/ABC, target uniq/abc)")
        assertEquals("source uniq/#ba7816bf, target uniq/#ba7816bf)", masked)
        assertEquals(masked, maskUniqIds(masked))
    }
}
