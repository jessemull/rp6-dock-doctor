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

    @Test
    fun aSerialWithSpacesIsMaskedWhole() {
        val token = maskUniqIds("uniq/ab 12345")
        assertFalse(token.contains("12345"))
        assertEquals(
            "key=$token id=$token hide=/dev/input/event9",
            maskUniqIds("key=uniq/AB 12345 id=uniq/ab 12345 hide=/dev/input/event9"),
        )
        assertEquals("[$token, $token]\nnext", maskUniqIds("[uniq/ab 12345, uniq/ab 12345]\nnext"))
        assertEquals("$token -> x", maskUniqIds("uniq/ab 12345 -> x"))
    }

    @Test
    fun anAddressUsedAsAPadsPathIsMasked() {
        val masked = maskUniqIds("key=045e:02e0/phys/AA:BB:CC:01:02:03 id=045e:02e0/phys/aa:bb:cc:01:02:03")
        val token = maskUniqIds("uniq/aa:bb:cc:01:02:03").removePrefix("uniq/")
        assertEquals("key=045e:02e0/phys/$token id=045e:02e0/phys/$token", masked)
    }

    @Test
    fun aUsbPortPathIsKept() {
        val path = "2020:0111/phys/usb-xhci-hcd.0.auto-1.2/input0"
        assertEquals(path, maskUniqIds(path))
    }
}
