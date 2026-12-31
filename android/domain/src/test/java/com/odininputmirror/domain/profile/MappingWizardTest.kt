package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MappingWizardTest {
    private val slots = mappingSlots(odinFallbackTraits())

    // A pad read through its own node: xpad sticks, a hat, triggers on Z/RZ.
    private val read =
        Layout(
            keys = setOf(0x130, 0x131, 0x133, 0x134, 0x136, 0x137, 0x13a, 0x13b, 0x13d, 0x13e),
            axes = setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x10, 0x11),
        )
    private val wizard = MappingWizard(wizardSteps(slots), read)

    @Test
    fun stepsFollowThePadOrderAndOnlyTargetRoles() {
        val steps = wizardSteps(slots)
        val roles = steps.map { it.role }
        assertEquals(listOf(GamepadRole.A, GamepadRole.B, GamepadRole.X, GamepadRole.Y), roles.take(4))
        assertEquals(24, roles.size)
        // Select and Start before the sticks; each stick tilted all four ways, then clicked.
        val leftX = roles.indexOf(GamepadRole.LEFTX)
        assertEquals(listOf(GamepadRole.BACK, GamepadRole.START), roles.subList(leftX - 2, leftX))
        assertEquals(
            listOf(
                "Left Stick Right",
                "Left Stick Left",
                "Left Stick Down",
                "Left Stick Up",
                "Left Stick Press",
            ),
            steps.subList(leftX, leftX + 5).map { it.prompt },
        )
        assertEquals(listOf(1, -1, 1, -1, 0), steps.subList(leftX, leftX + 5).map { it.direction })
        assertEquals(GamepadRole.RIGHTSTICK, roles.last())
    }

    @Test
    fun theRearButtonsAreAskedForLast() {
        val rear = odinFallbackTraits().let { it.copy(keys = it.keys + setOf(0x132, 0x135), rearKeys = true) }
        val roles = wizardSteps(mappingSlots(rear)).map { it.role }

        assertEquals(wizardSteps(slots).map { it.role } + listOf(GamepadRole.M1, GamepadRole.M2), roles)
    }

    private val leftX = wizardSteps(slots).indexOfFirst { it.role == GamepadRole.LEFTX }

    @Test
    fun aTriggerAlreadyMappedIsRefusedOnAStickStep() {
        val trigger = wizardSteps(slots).indexOfFirst { it.role == GamepadRole.LEFTTRIGGER }
        val pulled = wizard.accept(wizard.start().copy(index = trigger), CaptureResult.AxisButton(0x02, 1)).state

        val outcome = wizard.accept(pulled.copy(index = leftX), CaptureResult.AxisButton(0x02, 1))

        assertEquals(WizardVerdict.REFUSED, outcome.verdict)
        assertEquals("Tilt the stick for this one, not a trigger.", outcome.state.notice)
        assertNull(outcome.state.captured[GamepadRole.LEFTX])
    }

    @Test
    fun aGasOrBrakeAxisIsRefusedOnAStickStepEvenWithNoTriggerMapped() {
        for (code in listOf(0x09, 0x0a)) {
            val outcome = wizard.accept(wizard.start().copy(index = leftX), CaptureResult.AxisButton(code, 1))
            assertEquals("Tilt the stick for this one, not a trigger.", outcome.state.notice)
        }
    }

    @Test
    fun theOtherEndOfAStickMustBeTheSameAxisTheOtherWay() {
        val right = wizard.accept(wizard.start().copy(index = leftX), CaptureResult.AxisButton(0x00, 1)).state
        val sameWay = wizard.accept(right, CaptureResult.AxisButton(0x00, 1))
        assertEquals(WizardVerdict.REFUSED, sameWay.verdict)
        assertEquals("Tilt the same stick to the left.", sameWay.state.notice)
        assertEquals(WizardVerdict.REFUSED, wizard.accept(right, CaptureResult.AxisButton(0x01, -1)).verdict)
        val left = wizard.accept(right, CaptureResult.AxisButton(0x00, -1))
        assertEquals(WizardVerdict.ACCEPTED, left.verdict)
        // Earlier buttons were never set, so the walk goes back to the first of those.
        assertEquals(0, left.state.index)
        assertEquals(SdlSource.Axis(0), left.state.captured[GamepadRole.LEFTX])
    }

    @Test
    fun theOtherEndOfAnInvertedAxisIsItsPositiveValues() {
        val right = wizard.accept(wizard.start().copy(index = leftX), CaptureResult.AxisButton(0x00, -1)).state
        assertEquals(WizardVerdict.ACCEPTED, wizard.accept(right, CaptureResult.AxisButton(0x00, 1)).verdict)
    }

    @Test
    fun theOtherEndAloneSetsTheAxis() {
        val skipped = wizard.skip(wizard.start().copy(index = leftX))
        // Tilted left, the axis went negative: not inverted.
        val left = wizard.accept(skipped, CaptureResult.AxisButton(0x00, -1)).state
        assertEquals(SdlSource.Axis(0), left.captured[GamepadRole.LEFTX])
        assertTrue(GamepadRole.LEFTX in left.fresh)
    }

    @Test
    fun redoingAStickFromTheReviewAsksForBothEnds() {
        val review = wizard.start().copy(index = wizardSteps(slots).size)
        val redo = wizard.redo(review, GamepadRole.LEFTX)
        assertEquals(leftX, redo.index)
        val right = wizard.accept(redo, CaptureResult.AxisButton(0x00, 1)).state
        assertEquals(leftX + 1, right.index)
        val left = wizard.accept(right, CaptureResult.AxisButton(0x00, -1)).state
        assertEquals(leftX + 2, left.index)
        assertTrue(left.redoing)
        val down = wizard.accept(left, CaptureResult.AxisButton(0x01, 1)).state
        val up = wizard.accept(down, CaptureResult.AxisButton(0x01, -1)).state
        val click = wizard.accept(up, CaptureResult.Button(0x13d)).state
        // Nothing else was set, so the walk goes back to the first unset control.
        assertEquals(0, click.index)
        assertFalse(click.done)
        assertFalse(click.redoing)
    }

    @Test
    fun clickingAStickWalksItsTiltsThenItsClickAndReturns() {
        val atB = wizard.accept(wizard.start(), CaptureResult.Button(0x131)).state
        val redo = wizard.redo(atB, GamepadRole.LEFTSTICK)
        assertEquals(leftX, redo.index)
        val right = wizard.accept(redo, CaptureResult.AxisButton(0x00, 1)).state
        assertEquals(leftX + 1, right.index)
        val back = wizard.back(right)
        assertEquals(leftX, back.index)
        assertTrue(back.redoing)
        val interrupted = wizard.back(back)
        assertEquals(1, interrupted.index)
        assertFalse(interrupted.redoing)
        val again = wizard.redo(interrupted, GamepadRole.LEFTSTICK)
        val kept = wizard.accept(again, CaptureResult.AxisButton(0x00, 1)).state
        assertEquals(SdlSource.Axis(0), kept.captured[GamepadRole.LEFTX])
        val skipped = wizard.skip(kept)
        assertEquals(leftX + 2, skipped.index)
        assertTrue(skipped.redoing)
    }

    @Test
    fun pressAdvances() {
        val after = wizard.accept(wizard.start(), CaptureResult.Button(0x131))
        assertEquals(WizardVerdict.ACCEPTED, after.verdict)
        assertEquals(1, after.state.index)
        assertEquals(SdlSource.Button(1), after.state.captured[GamepadRole.A])
    }

    @Test
    fun theSameControlCanFillTwoRoles() {
        val first = wizard.accept(wizard.start(), CaptureResult.Button(0x131)).state
        val again = wizard.accept(first, CaptureResult.Button(0x131))
        assertEquals(WizardVerdict.ACCEPTED, again.verdict)
        assertEquals(SdlSource.Button(1), again.state.captured[GamepadRole.A])
        assertEquals(SdlSource.Button(1), again.state.captured[GamepadRole.B])
        assertEquals(2, again.state.index)
    }

    @Test
    fun skipLeavesRoleOut() {
        val skipped = wizard.skip(wizard.start())
        assertEquals(1, skipped.index)
        assertNull(skipped.captured[GamepadRole.A])
    }

    @Test
    fun backReopensPreviousAndANewPressReplaces() {
        val first = wizard.accept(wizard.start(), CaptureResult.Button(0x131)).state
        val back = wizard.back(first)
        assertEquals(0, back.index)
        val replaced = wizard.accept(back, CaptureResult.Button(0x130)).state
        assertEquals(SdlSource.Button(0), replaced.captured[GamepadRole.A])
    }

    @Test
    fun stickStepStoresWholeAxisWithSign() {
        val atLeftX = wizard.start().copy(index = wizardSteps(slots).indexOfFirst { it.role == GamepadRole.LEFTX })
        // Pushed right, the axis went NEGATIVE: an inverted axis.
        val result = wizard.accept(atLeftX, CaptureResult.AxisButton(0x00, -1)).state
        assertEquals(SdlSource.Axis(0, inverted = true), result.captured[GamepadRole.LEFTX])
    }

    @Test
    fun triggerAxisStoresItsHalfAndHatStoresDirection() {
        val steps = wizardSteps(slots)
        val atTrigger = wizard.start().copy(index = steps.indexOfFirst { it.role == GamepadRole.LEFTTRIGGER })
        assertEquals(
            SdlSource.Axis(2, half = 1),
            wizard.accept(atTrigger, CaptureResult.AxisButton(0x02, 1)).state.captured[GamepadRole.LEFTTRIGGER],
        )
        val atUp = wizard.start().copy(index = steps.indexOfFirst { it.role == GamepadRole.DPUP })
        assertEquals(
            SdlSource.Hat(0, 1),
            wizard.accept(atUp, CaptureResult.AxisButton(0x11, -1)).state.captured[GamepadRole.DPUP],
        )
    }

    @Test
    fun controlOutsideTheLayoutIsRefused() {
        val result = wizard.accept(wizard.start(), CaptureResult.Button(0x2c0))
        assertEquals(WizardVerdict.REFUSED, result.verdict)
        assertFalse(GamepadRole.A in result.state.captured)
    }

    @Test
    fun startFromPrefillsAndFinishProducesTheMapping() {
        val prefilled =
            MappingWizard(wizardSteps(slots), read, SdlMapping.parseFields(listOf("a:b1", "b:b0", "guide:b9")))
        val state = prefilled.start()
        assertEquals(SdlSource.Button(1), state.captured[GamepadRole.A])
        assertEquals(SdlSource.Button(0), state.captured[GamepadRole.B])
        // Prefill is kept, but the walk still starts at the first control.
        assertEquals(0, state.index)
        assertEquals("a:b1,b:b0", prefilled.finish(state).format())
        val complete =
            MappingWizard(
                wizardSteps(slots),
                read,
                SdlMapping(wizardSteps(slots).associate { it.role to SdlSource.Button(0) }),
            )
        assertEquals(0, complete.start().index)
        assertFalse(complete.start().done)
    }

    @Test
    fun doneAfterTheLastStep() {
        var state = wizard.start()
        repeat(wizardSteps(slots).size) { state = wizard.skip(state) }
        assertTrue(state.done)
    }

    @Test
    fun aPrefilledSwapCanBeFixedByPressingEachButton() {
        // The database had A and B swapped. Pressing the real A at step A is accepted although B's
        // pre-filled entry names it too; B keeps that entry until its own step is pressed.
        val prefilled = MappingWizard(wizardSteps(slots), read, SdlMapping.parseFields(listOf("a:b1", "b:b0")))
        val fixedA = prefilled.accept(prefilled.start(), CaptureResult.Button(0x130))
        assertEquals(WizardVerdict.ACCEPTED, fixedA.verdict)
        assertEquals(SdlSource.Button(0), fixedA.state.captured[GamepadRole.A])
        assertEquals(SdlSource.Button(0), fixedA.state.captured[GamepadRole.B])
        val fixedB = prefilled.accept(fixedA.state, CaptureResult.Button(0x131))
        assertEquals(WizardVerdict.ACCEPTED, fixedB.verdict)
        assertEquals("a:b0,b:b1", prefilled.finish(fixedB.state).format())
    }

    @Test
    fun aControlPressedThisSessionCanFillTheNextRoleToo() {
        val prefilled = MappingWizard(wizardSteps(slots), read, SdlMapping.parseFields(listOf("a:b1")))
        val first = prefilled.accept(prefilled.start(), CaptureResult.Button(0x130)).state
        val again = prefilled.accept(first, CaptureResult.Button(0x130))
        assertEquals(WizardVerdict.ACCEPTED, again.verdict)
        assertEquals(SdlSource.Button(0), again.state.captured[GamepadRole.B])
    }

    @Test
    fun aDpadPressIsRefusedOnEitherEndOfAStickStep() {
        for (first in listOf(true, false)) {
            var state = wizard.start().copy(index = leftX)
            state = if (first) state else wizard.skip(state)
            val outcome = wizard.accept(state, CaptureResult.AxisButton(0x10, -1))
            assertEquals(WizardVerdict.REFUSED, outcome.verdict)
            assertEquals("Tilt the stick for this one, not the D-pad.", outcome.state.notice)
            assertEquals(state.index, outcome.state.index)
            assertFalse(GamepadRole.LEFTX in outcome.state.captured)
        }
    }

    @Test
    fun anAcceptedPressIsRememberedForItsRoleAndItsStep() {
        val press = CaptureResult.Button(0x130)

        val state = wizard.accept(wizard.start(), press).state

        assertEquals(mapOf(GamepadRole.A to press), state.pressed)
        assertEquals(mapOf(0 to press), state.stepPresses)
    }

    @Test
    fun nothingPressedMeansNothingChanged() {
        val prefilled = MappingWizard(wizardSteps(slots), read, SdlMapping.parseFields(listOf("a:b1")))
        var state = prefilled.start()
        assertFalse(state.changed)
        state = prefilled.skip(state)
        assertFalse(state.changed)
        assertTrue(prefilled.accept(state, CaptureResult.Button(0x133)).state.changed)
    }

    @Test
    fun aPressThatIsNothingAsThePadPlaysIsRefusedAndTheStepStays() {
        val start = wizard.start()

        val outcome = wizard.accept(start, CaptureResult.Button(0x13d), hasRole = false)

        assertEquals(WizardVerdict.REFUSED, outcome.verdict)
        assertEquals(start.index, outcome.state.index)
        assertEquals("That control isn't one this controller reports here.", outcome.state.notice)
        assertFalse(outcome.state.changed)
    }

    @Test
    fun anAxisPressThatIsNothingAsThePadPlaysIsRefused() {
        val start = wizard.start()
        val outcome = wizard.accept(start, CaptureResult.AxisButton(0x02, 1), hasRole = false)
        assertEquals(WizardVerdict.REFUSED, outcome.verdict)
        assertEquals(start.index, outcome.state.index)
    }

    @Test
    fun aLogLineThatIsNotAFinishedPressIsIgnored() {
        val start = wizard.start()
        val notPresses =
            listOf(
                CaptureResult.Forwarded(1, 0x130, 1),
                CaptureResult.Raw(1, 0x130, 1),
                CaptureResult.Rest(0, 0),
                CaptureResult.Press(axis = false, 0x130, 0, down = true),
                CaptureResult.Stick(0, 1, 1, 1),
            )
        for (state in listOf(start, start.copy(index = leftX))) {
            for (result in notPresses) {
                for (hasRole in listOf(true, false)) {
                    val expected = WizardOutcome(state, WizardVerdict.IGNORED)
                    assertEquals("$result", expected, wizard.accept(state, result, hasRole))
                }
            }
        }
    }

    @Test
    fun aHatOrAxisThePadDoesNotDeclareIsRefused() {
        val outcome = wizard.accept(wizard.start(), CaptureResult.AxisButton(0x12, 1))
        assertEquals(WizardVerdict.REFUSED, outcome.verdict)
        assertNull(outcome.state.captured[GamepadRole.A])
        // Past the hats, on a stick step: not a d-pad, and not an axis of this pad either.
        val past = wizard.accept(wizard.start().copy(index = leftX), CaptureResult.AxisButton(0x18, 1))
        assertEquals(WizardVerdict.REFUSED, past.verdict)
        assertNull(past.state.captured[GamepadRole.LEFTX])
    }
}
