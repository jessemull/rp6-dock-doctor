package com.odininputmirror.ui

import com.odininputmirror.data.PadReading
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private val DECLARED = Layout(setOf(0x130), setOf(0))

internal fun padReading(layout: Layout? = DECLARED) =
    PadReading(
        faceLink = FaceLink.NONE,
        meaning = ControllerMeaning(ControllerMapping(), emptySet(), emptySet(), emptyList()),
        layout = layout,
        profile = null,
    )

class SetupReadsTest {
    private val key = MappingKey("045e:02e0")
    private var asked = 0
    private var answer: () -> PadReading = { padReading() }
    private var declared: Layout? = DECLARED
    private val reads =
        SetupReads({ declared }) { _, _, _ ->
            asked++
            answer()
        }

    @Test
    fun oneReadServesEveryoneUntilItIsForgotten() {
        assertNull(reads.ready(key, PATH, 1))
        val first = reads.of(key, PATH, 1)
        assertSame(first, reads.of(key, PATH, 1))
        assertSame(first, reads.ready(key, PATH, 1))
        assertEquals(1, asked)

        reads.forget()

        assertNull(reads.ready(key, PATH, 1))
        reads.of(key, PATH, 1)
        assertEquals(2, asked)
    }

    @Test
    fun anotherPadNodeOrPlayerIsReadForItself() {
        reads.of(key, PATH, 1)
        assertNull(reads.ready(MappingKey("054c:0ce6"), PATH, 1))
        assertNull(reads.ready(key, "/dev/input/event10", 1))
        assertNull(reads.ready(key, PATH, 2))
    }

    @Test
    fun aReadThatFailedIsAskedAgain() {
        answer = { padReading(layout = null) }
        reads.of(key, PATH, 1)
        assertNull(reads.ready(key, PATH, 1))
    }

    @Test
    fun aReadBegunBeforeAForgetIsNotKeptAfterIt() {
        answer = {
            reads.forget()
            padReading()
        }
        assertNotNull(reads.of(key, PATH, 1))
        assertNull(reads.ready(key, PATH, 1))
    }

    @Test
    fun onlyADifferentAnswerIsOutOfDate() {
        assertFalse(reads.outOfDate(PATH, padReading()))
        declared = null
        assertFalse(reads.outOfDate(PATH, padReading()))
        declared = Layout(setOf(0x131), setOf(0))
        assertTrue(reads.outOfDate(PATH, padReading()))
    }

    private companion object {
        const val PATH = "/dev/input/event9"
    }
}
