package com.odininputmirror.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAccessTest {
    @Test
    fun onlyARefusalWithNoDialogOpensSettings() {
        assertTrue(deniedWithoutAsking(granted = false, explainedBefore = false, explainsAfter = false))
        // The first and the second refusal both came from a dialog the user just answered.
        assertFalse(deniedWithoutAsking(granted = false, explainedBefore = false, explainsAfter = true))
        assertFalse(deniedWithoutAsking(granted = false, explainedBefore = true, explainsAfter = false))
        assertFalse(deniedWithoutAsking(granted = true, explainedBefore = false, explainsAfter = false))
    }
}
