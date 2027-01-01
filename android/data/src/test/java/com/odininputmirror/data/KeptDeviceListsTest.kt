package com.odininputmirror.data

import com.odininputmirror.data.AndroidInputDeviceRepository.ProcInputEntry
import com.odininputmirror.domain.model.FrameworkDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class KeptDeviceListsTest {
    private var kernel = listOf(entry(7), entry(9))
    private var android = listOf(FrameworkDevice("/dev/input/event7", "Pad", 1, 1, keyLayoutFile = null))
    private var state: Any = "ids 7 9"
    private var now = 1_000L
    private var kernelReads = 0
    private var androidReads = 0

    private val kept =
        KeptDeviceLists(
            readKernel = { kernel.also { kernelReads++ } },
            readAndroid = { android.also { androidReads++ } },
            stateNow = { state },
            nowMs = { now },
        )

    private fun read() = kept.current().also { it.kernel to it.android }

    @Test
    fun nothingIsReadAgainWhileNothingChanges() {
        val first = read()
        repeat(5) {
            now += 2_500
            assertSame(first, read())
        }
        assertEquals(1 to 1, kernelReads to androidReads)
    }

    @Test
    fun aControllerComingOrGoingIsReadAtOnce() {
        read()
        state = "ids 7 9 12"
        kernel = kernel + entry(12)

        assertEquals(3, read().kernel.size)
        assertEquals(2 to 2, kernelReads to androidReads)
    }

    @Test
    fun aMissedChangeIsFoundByTheSlowCheck() {
        read()
        kernel = listOf(entry(7))
        now += KeptDeviceLists.CONFIRM_MS

        assertEquals(1, read().kernel.size)
        assertEquals(2 to 2, kernelReads to androidReads)
    }

    @Test
    fun theSlowCheckCostsOneReadWhenNothingWasMissed() {
        val first = read()
        now += KeptDeviceLists.CONFIRM_MS
        assertSame(first, read())
        assertSame(first, read())
        assertEquals(2 to 1, kernelReads to androidReads)
    }

    @Test
    fun aFailedReadIsNotKept() {
        val good = kernel
        kernel = emptyList()
        read()
        kernel = good
        assertEquals(2, read().kernel.size)

        val listed = android
        state = "changed"
        android = emptyList()
        read()
        android = listed
        assertEquals(1, read().android.size)
    }

    @Test
    fun aSlowCheckThatFailsReadsAgain() {
        read()
        val good = kernel
        now += KeptDeviceLists.CONFIRM_MS
        kernel = emptyList()
        val after = kept.current()
        kernel = good
        assertEquals(2, after.kernel.size)
    }

    @Test
    fun aReadingWithoutTheBuiltInPadIsNotKept() {
        val first = read()
        first.incomplete = true
        assertNotSame(first, read())
    }

    @Test
    fun droppingItReadsAgain() {
        read()
        kept.drop()
        read()
        assertEquals(2 to 2, kernelReads to androidReads)
    }

    @Test
    fun callersArrivingTogetherShareOneRead() {
        val reads = AtomicInteger()
        val started = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val shared =
            KeptDeviceLists(
                readKernel = {
                    reads.incrementAndGet()
                    started.countDown()
                    answer.await()
                    kernel
                },
                readAndroid = { android },
                stateNow = { state },
                nowMs = { now },
            )
        val callers = List(4) { thread { shared.current().kernel } }
        started.await()
        answer.countDown()
        callers.forEach { it.join() }
        assertEquals(1, reads.get())
    }

    private companion object {
        fun entry(number: Int) =
            ProcInputEntry(
                name = "Pad $number",
                handlers = listOf("event$number"),
                path = "/dev/input/event$number",
                eventName = "event$number",
                bus = 5,
                vendorId = 1,
                productId = number,
            )
    }
}
