package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.Binding
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlRef
import com.odininputmirror.domain.model.ControllerMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class LocalPadCaptureTest {
    private val stick = AxisRange(-32767, 32767, 0)

    private fun key(
        code: Int,
        value: Int,
    ) = PadEvent(0x01, code, value)

    private fun axis(
        code: Int,
        value: Int,
    ) = PadEvent(0x03, code, value)

    @Test
    fun aButtonStepLatchesTheFirstPressAndNothingAfterIt() {
        val capture = LocalPadCapture()
        capture.beginCapture(CaptureKind.BUTTON, 1)
        capture.feed(key(0x130, 0))
        capture.feed(key(0x130, 1))
        capture.feed(key(0x131, 1))
        assertEquals(listOf<CaptureResult>(CaptureResult.Button(0x130)), capture.readCaptures(0).results)
    }

    @Test
    fun anAxisPushedPastItsDeflectionLatchesAsAButtonWithItsDirection() {
        val capture = LocalPadCapture()
        capture.beginCapture(CaptureKind.BUTTON, 1)
        capture.feed(axis(0x01, -10_000), stick)
        capture.feed(axis(0x01, -30_000), stick)
        assertEquals(listOf<CaptureResult>(CaptureResult.AxisButton(0x01, -1)), capture.readCaptures(0).results)
    }

    @Test
    fun aStickStepLatchesOnceASecondAxisMoves() {
        val capture = LocalPadCapture()
        capture.beginCapture(CaptureKind.STICK, 1)
        capture.feed(axis(0x00, 30_000), stick)
        capture.feed(axis(0x00, 31_000), stick)
        capture.feed(axis(0x01, -30_000), stick)
        assertEquals(listOf<CaptureResult>(CaptureResult.Stick(0x00, 0x01, 1, -1)), capture.readCaptures(0).results)
    }

    @Test
    fun aPressStepReportsDownAndUpAndARenewalKeepsWhatIsHeld() {
        val capture = LocalPadCapture()
        capture.beginCapture(CaptureKind.PRESS, 1)
        capture.feed(key(0x13d, 1))
        capture.feed(key(0x13d, 2))
        capture.feed(key(0x13d, 0))
        capture.feed(axis(0x00, 20_000), stick)
        capture.feed(axis(0x00, 28_000), stick)
        capture.beginCapture(CaptureKind.PRESS, 1)
        capture.feed(axis(0x00, 17_000), stick)
        capture.feed(axis(0x00, 2_000), stick)
        capture.feed(axis(0x00, -30_000), stick)
        assertEquals(
            listOf(
                CaptureResult.Press(axis = false, 0x13d, 0, down = true),
                CaptureResult.Press(axis = false, 0x13d, 0, down = false),
                CaptureResult.Press(axis = true, 0x00, 1, down = true),
                CaptureResult.Press(axis = true, 0x00, 1, down = false),
                CaptureResult.Press(axis = true, 0x00, -1, down = true),
            ),
            capture.readCaptures(0).results,
        )
    }

    @Test
    fun anAxisWithNoKnownTravelNeverLatches() {
        val capture = LocalPadCapture()
        capture.beginCapture(CaptureKind.BUTTON, 1)
        capture.feed(axis(0x01, -30_000))
        assertTrue(capture.readCaptures(0).results.isEmpty())
    }

    @Test
    fun monitoringLogsEachEventAndWhatWouldBeForwardedForIt() {
        val simulator =
            BindingSimulator(
                ControllerMapping(listOf(Binding(ControlRef.button(0x130), ControlRef.button(0x131)))),
                emptySet(),
                emptySet(),
            )
        val capture = LocalPadCapture(forwarded = { simulator })
        capture.feed(key(0x130, 1))
        capture.beginMonitor(1)
        capture.feed(PadEvent(0x00, 0, 0))
        capture.feed(key(0x130, 1))
        val read = capture.readCaptures(0)
        assertEquals(
            listOf(CaptureResult.Raw(0x01, 0x130, 1), CaptureResult.Forwarded(0x01, 0x131, 1)),
            read.results,
        )
        capture.endMonitor(1)
        capture.feed(key(0x130, 0))
        assertTrue(capture.readCaptures(read.offset).results.isEmpty())
    }

    @Test
    fun aCaptureEndsMonitoringAndClearingEmptiesTheLog() {
        val capture = LocalPadCapture()
        capture.beginMonitor(1)
        capture.feed(key(0x130, 1))
        capture.beginCapture(CaptureKind.BUTTON, 1)
        capture.feed(key(0x131, 1))
        assertEquals(2, capture.readCaptures(0).results.size)
        capture.clearCaptures()
        assertEquals(0L, capture.readCaptures(0).offset)
    }

    @Test
    fun inputIsNotBlockedWhileTheMonitorBuildsItsSimulator() {
        lateinit var capture: LocalPadCapture
        var fed = false
        capture =
            LocalPadCapture(forwarded = {
                val input = thread { capture.feed(key(0x130, 1)) }
                input.join(TIMEOUT_MS)
                fed = !input.isAlive
                null
            })

        capture.beginMonitor(1)

        assertTrue(fed)
    }

    @Test
    fun aMonitorEndedWhileItsSimulatorIsBuiltStaysEnded() {
        lateinit var capture: LocalPadCapture
        capture =
            LocalPadCapture(forwarded = {
                capture.endMonitor(1)
                null
            })

        capture.beginMonitor(1)
        capture.feed(key(0x130, 1))

        assertTrue(capture.readCaptures(0).results.isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 2_000L
    }
}
