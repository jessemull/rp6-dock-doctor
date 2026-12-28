package com.odininputmirror.data

import android.content.Context
import com.odininputmirror.domain.model.DockController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SessionChoiceStoreTest {
    private val prefs =
        RuntimeEnvironment.getApplication().getSharedPreferences("session_choice_test", Context.MODE_PRIVATE)
    private var boot = 3

    private fun store() = SessionChoiceStore(prefs) { boot }

    @Test
    fun theSwitchOutlivesTheProcessUntilCleared() {
        assertNull(store().choice)
        store().choice = DockController.BuiltIn
        assertEquals(DockController.BuiltIn, store().choice)

        store().choice = null
        assertNull(store().choice)
    }

    @Test
    fun aSwitchFromBeforeARebootIsNotKept() {
        store().choice = DockController.BuiltIn
        boot = 4

        assertNull(store().choice)
    }
}
