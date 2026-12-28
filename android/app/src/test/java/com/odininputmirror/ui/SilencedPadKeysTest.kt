package com.odininputmirror.ui

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilencedPadKeysTest {
    private val keys = SilencedPadKeys()

    @Test
    fun theReleaseOfAButtonHeldThroughTheSilenceIsConsumedOnce() {
        assertTrue(keys.consume(1, START, ACTION_DOWN, silenced = true))
        assertTrue(keys.consume(1, START, ACTION_UP, silenced = false))
        assertFalse(keys.consume(1, START, ACTION_DOWN, silenced = false))
        assertFalse(keys.consume(1, START, ACTION_UP, silenced = false))
    }

    @Test
    fun aButtonPressedAfterTheSilenceIsTheScreens() {
        assertFalse(keys.consume(1, START, ACTION_DOWN, silenced = false))
        assertFalse(keys.consume(1, START, ACTION_UP, silenced = false))
    }

    private companion object {
        const val START = 108
    }
}
