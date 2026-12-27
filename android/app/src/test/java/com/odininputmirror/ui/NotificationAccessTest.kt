package com.odininputmirror.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAccessTest {
    private fun opensSettings(
        granted: Boolean = false,
        askedBefore: Boolean = true,
        explainedBefore: Boolean = false,
        explainsAfter: Boolean = false,
    ) = deniedWithoutAsking(granted, askedBefore, explainedBefore, explainsAfter)

    @Test
    fun onlyARefusalWithNoDialogOpensSettings() {
        assertTrue(opensSettings())
        // The first and the second refusal both came from a dialog the user just answered.
        assertFalse(opensSettings(explainsAfter = true))
        assertFalse(opensSettings(explainedBefore = true))
        assertFalse(opensSettings(granted = true))
    }

    @Test
    fun dismissingTheVeryFirstDialogStaysInTheApp() {
        assertFalse(opensSettings(askedBefore = false))
    }
}
