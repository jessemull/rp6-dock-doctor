package com.odininputmirror.data

import android.os.DeadObjectException
import android.os.IBinder
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PServerExecTest {
    private var failure: Exception? = null
    private var transactions = 0
    private var nowNs = 1_000_000_000L

    private val binder =
        Proxy.newProxyInstance(IBinder::class.java.classLoader, arrayOf(IBinder::class.java)) { _, method, _ ->
            when (method.name) {
                "isBinderAlive" -> true
                "transact" -> {
                    transactions++
                    failure?.let { throw it }
                    true
                }
                else -> null
            }
        } as IBinder

    private val exec = PServerExec(lookup = { binder }, nanoTime = { nowNs })

    @Test
    fun aServiceThatAnswersIsAvailableAndAskedOnlyOnce() {
        assertTrue(exec.isAvailable)
        assertEquals(PrivilegedServiceStatus.Available, exec.status)
        assertEquals(1, transactions)
    }

    @Test
    fun aDeadServiceIsUnresponsiveAndProbedAgainOnlyAfterADoublingBackoff() {
        failure = DeadObjectException()

        assertFalse(exec.isAvailable)
        assertTrue(exec.isRegisteredButUnresponsive)
        assertEquals(PrivilegedServiceStatus.Unresponsive, exec.status)
        assertEquals(1, transactions)

        advanceSeconds(59)
        assertFalse(exec.isAvailable)
        assertEquals(1, transactions)

        advanceSeconds(2)
        assertFalse(exec.isAvailable)
        assertEquals(2, transactions)

        advanceSeconds(61)
        assertFalse(exec.isAvailable)
        assertEquals(2, transactions)

        failure = null
        advanceSeconds(60)
        assertTrue(exec.isAvailable)
        assertEquals(3, transactions)
    }

    @Test
    fun aRefusalIsReportedAsAccessDeniedRatherThanUnresponsive() {
        failure = SecurityException()

        assertFalse(exec.isAvailable)
        assertEquals(PrivilegedServiceStatus.AccessDenied, exec.status)
    }

    private fun advanceSeconds(seconds: Long) {
        nowNs += seconds * 1_000_000_000L
    }
}
