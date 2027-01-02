package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldDirectionsTest {
    private val directions = HeldDirections()

    @Test
    fun anotherControllersIdleStickDoesNotEndAHeldDirection() {
        assertTrue(directions.moved(HeldDirections.RAW, UP))
        assertFalse(directions.moved(7, 0))
        assertEquals(UP, directions.held)
        assertTrue(directions.released(HeldDirections.RAW, UP))
        assertEquals(0, directions.held)
    }

    @Test
    fun theNewestPushWinsAndTheOlderOneDoesNotComeBack() {
        directions.moved(7, UP)
        assertTrue(directions.moved(8, DOWN))
        assertFalse("still up, as it says all the time", directions.moved(7, UP))
        assertFalse(directions.moved(7, 0))
        assertEquals(DOWN, directions.held)
    }

    @Test
    fun aDirectionLetGoAfterAnotherControllerTookOverCanBePressedAgain() {
        directions.moved(HeldDirections.RAW, UP)
        directions.moved(7, DOWN)
        assertFalse(directions.released(HeldDirections.RAW, UP))
        assertTrue(directions.moved(HeldDirections.RAW, UP))
        assertEquals(UP, directions.held)
    }

    @Test
    fun lettingGoOfAnOlderDirectionKeepsTheNewerOne() {
        directions.moved(HeldDirections.RAW, UP)
        directions.moved(HeldDirections.RAW, DOWN)
        assertFalse(directions.released(HeldDirections.RAW, UP))
        assertEquals(DOWN, directions.held)
    }

    @Test
    fun aDirectionHeldBeforeTheRawStreamTookOverEndsWhenItsOwnControllerLetsGo() {
        directions.moved(7, DOWN)
        assertTrue(directions.moved(7, 0))
        assertEquals(0, directions.held)
        // Once the stream holds one, the controller's own idle events leave it be.
        directions.moved(HeldDirections.RAW, UP)
        assertFalse(directions.moved(7, 0))
        assertEquals(UP, directions.held)
    }

    private companion object {
        const val UP = 19
        const val DOWN = 20
    }
}
