package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.seats
import com.odininputmirror.domain.model.withSeats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidMirrorRuntimeRepositoryTest {
    private val repository = AndroidMirrorRuntimeRepository(MemorySharedPreferences())
    private val extra = ExtraPadSlot(slot = 2, source = "/dev/input/event5", hideNodes = listOf("/dev/input/event5"))
    private val request =
        MirrorStartRequest(
            source = "/dev/input/event3",
            target = "/dev/input/event1",
            homeAsBack = true,
            selectR1Home = false,
            sourceGuid = "source",
            targetGuid = "target",
            hideNodes = listOf("/dev/input/event3", "/dev/input/event4"),
            extraPads = listOf(extra),
        )

    @Test
    fun aStartIsRememberedUntilCleared() {
        repository.saveStarted(request, startedAt = 42)

        val state = repository.getRuntime()
        assertEquals("/dev/input/event3", state.source)
        assertEquals("/dev/input/event1", state.target)
        assertEquals("source", state.sourceGuid)
        assertEquals("target", state.targetGuid)
        assertEquals(true, state.expectedRunning)
        assertEquals(42L, state.startedAt)
        assertEquals(request.hideNodes, state.startedHideNodes)
        assertEquals(listOf(2), state.startedExtraPads.map { it.slot })

        repository.clear()
        assertEquals(MirrorRuntimeState(), repository.getRuntime())
    }

    @Test
    fun controllersThatMovedAreReadBackInTheirNewSeats() {
        repository.saveStarted(request.copy(sourceStableId = "uniq/1"), startedAt = 1)
        val started = repository.getRuntime()
        val swapped = MirrorSeats(started.seats.pads.map { it.copy(slot = 3 - it.slot) }, playerOnePaused = false)

        repository.saveSeats(swapped)
        assertEquals(started.withSeats(swapped), repository.getRuntime())
        assertEquals("/dev/input/event5", repository.getRuntime().source)
        assertEquals(
            "uniq/1",
            repository
                .getRuntime()
                .startedExtraPads
                .single()
                .sourceStableId,
        )

        repository.saveSeats(swapped.copy(playerOnePaused = true))
        assertNull(repository.getRuntime().source)
        assertEquals("/dev/input/event5", repository.getRuntime().pausedPlayerOne?.source)

        repository.saveStarted(request, startedAt = 2)
        assertNull(repository.getRuntime().pausedPlayerOne)
        val held = extra.copy(slot = 1)
        repository.saveStarted(request.copy(source = "", playerOne = false, pausedPlayerOne = held), startedAt = 3)
        assertEquals(held, repository.getRuntime().pausedPlayerOne)
    }

    @Test
    fun extraPadsAndTheExpectationChangeWithoutANewStart() {
        repository.saveStarted(request.copy(source = ""), startedAt = 1)
        assertNull(repository.getRuntime().source)

        repository.saveStartedExtraPads(emptyList())
        repository.setExpectedRunning(false)

        assertEquals(emptyList<ExtraPadSlot>(), repository.getRuntime().startedExtraPads)
        assertFalse(repository.getRuntime().expectedRunning)
        assertEquals("/dev/input/event1", repository.getRuntime().target)
    }
}
