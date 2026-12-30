package com.odininputmirror

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.odininputmirror.data.LogSalt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LogSaltTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun tokenWithSalt(salt: String): String {
        context
            .getSharedPreferences("log_salt", Context.MODE_PRIVATE)
            .edit()
            .putString("salt", salt)
            .commit()
        LogSalt.init(context)
        return maskUniqIds("uniq/aa:bb:cc:dd:ee:ff")
    }

    @Test
    fun oneAddressReadsDifferentlyOnAnotherInstall() {
        val first = tokenWithSalt("first")
        assertNotEquals(first, tokenWithSalt("second"))
        assertEquals(first, tokenWithSalt("first"))
    }
}
