package com.odininputmirror.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** A test runs on Android's main thread here. */
@RunWith(RobolectricTestRunner::class)
class AppLogTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file get() = File(temp.root, "app.log")

    @Before
    fun logHere() = AppLog.init(temp.root)

    @After
    fun finish() = AppLog.clear()

    @Test
    fun theMainThreadNeverWaitsForTheDisk() {
        // Stands for a slow disk: nothing is written until the lines before it are.
        val disk = CountDownLatch(1)
        AppLog.onWriter { disk.await() }

        AppLog.i("Test", "from the main thread")
        val written = file.exists()
        // Before the check, so a failure is reported rather than hanging the run.
        disk.countDown()

        assertEquals(false, written)
        assertEquals(listOf("from the main thread"), messages())
    }

    @Test
    fun linesAreKeptInOrderAndReadWhole() {
        repeat(50) { AppLog.i("Test", "line $it") }
        assertEquals((0 until 50).map { "line $it" }, messages())
    }

    @Test
    fun clearingTakesTheLinesStillWaitingToo() {
        repeat(50) { AppLog.i("Test", "line $it") }
        AppLog.clear()
        assertEquals("", AppLog.read())
    }

    @Test
    fun anotherThreadWritesItsOwnLineAtOnce() {
        thread { AppLog.w("Test", "from a worker", IllegalStateException("why")) }.join()
        assertEquals(true, file.readText().endsWith("W Test: from a worker [IllegalStateException: why]\n"))
    }

    private fun messages() =
        AppLog
            .read()
            .lines()
            .filter { it.isNotEmpty() }
            .map { it.substringAfter("Test: ") }
}
