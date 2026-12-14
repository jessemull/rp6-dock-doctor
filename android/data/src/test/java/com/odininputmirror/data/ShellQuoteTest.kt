package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ShellQuoteTest {
    @Test
    fun wrapsPlainTextInSingleQuotes() {
        assertEquals("'/dev/input/event9'", "/dev/input/event9".shellQuote())
    }

    @Test
    fun escapesEmbeddedSingleQuotes() {
        // POSIX: end quote, literal '"', reopen quote around the rest.
        assertEquals("'it'\"'\"'s fine'", "it's fine".shellQuote())
    }

    @Test
    fun emptyStringIsQuoted() {
        assertEquals("''", "".shellQuote())
    }
}
