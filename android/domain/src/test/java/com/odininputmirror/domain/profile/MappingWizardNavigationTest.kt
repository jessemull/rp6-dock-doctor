package com.odininputmirror.domain.profile

import com.odininputmirror.domain.fixtures.odinFallbackTraits
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.mappingSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MappingWizardNavigationTest {
    private val steps = wizardSteps(mappingSlots(odinFallbackTraits()))
    private val wizard =
        MappingWizard(
            steps,
            Layout(keys = setOf(0x130, 0x131), axes = setOf(0x00, 0x01, 0x10, 0x11)),
        )

    private fun indexOf(role: GamepadRole) = steps.indexOfFirst { it.role == role }

    @Test
    fun everyRoleHasItsOwnOnScreenName() {
        val names = GamepadRole.entries.associateWith { roleLabel(it) }

        assertEquals(GamepadRole.entries.size, names.values.toSet().size)
        assertEquals("View", names[GamepadRole.BACK])
        assertEquals("Menu", names[GamepadRole.START])
        assertEquals("Left stick click", names[GamepadRole.LEFTSTICK])
        assertEquals("Right stick up/down", names[GamepadRole.RIGHTY])
    }

    @Test
    fun aClickOnAStickStepIsRefusedAndAsksForATilt() {
        val start = wizard.start().copy(index = indexOf(GamepadRole.LEFTX))

        val outcome = wizard.accept(start, CaptureResult.Button(0x130))

        assertEquals(WizardVerdict.REFUSED, outcome.verdict)
        assertEquals("Tilt the stick for this one, without clicking it.", outcome.state.notice)
        assertEquals(start.index, outcome.state.index)
    }

    @Test
    fun monitorReadingsAreIgnoredRatherThanRefused() {
        val start = wizard.start()
        val readings =
            listOf(
                CaptureResult.Forwarded(1, 0x130, 1),
                CaptureResult.Raw(1, 0x130, 1),
                CaptureResult.Rest(0x00, 0),
            )

        readings.forEach {
            val outcome = wizard.accept(start, it)
            assertEquals(WizardVerdict.IGNORED, outcome.verdict)
            assertEquals(start, outcome.state)
        }
    }

    @Test
    fun eachHatDirectionIsStoredWithItsMask() {
        val cases =
            listOf(
                Triple(0x10, -1, SdlSource.Hat(0, 8)),
                Triple(0x10, 1, SdlSource.Hat(0, 2)),
                Triple(0x11, -1, SdlSource.Hat(0, 1)),
                Triple(0x11, 1, SdlSource.Hat(0, 4)),
            )

        cases.forEach { (code, sign, hat) ->
            val outcome = wizard.accept(wizard.start(), CaptureResult.AxisButton(code, sign))
            assertEquals(hat, outcome.state.captured[GamepadRole.A])
        }
    }

    @Test
    fun aRightStickRedoWalksOnlyTheRightStick() {
        val review = wizard.start().copy(index = steps.size)

        val redo = wizard.redo(review, GamepadRole.RIGHTY)

        assertEquals(indexOf(GamepadRole.RIGHTX), redo.jumpStart)
        assertEquals(indexOf(GamepadRole.RIGHTSTICK), redo.jumpEnd)
    }

    @Test
    fun skippingTheLastRedoStepOrBackingOutOfTheFirstEndsTheRedo() {
        val redo = wizard.redo(wizard.start().copy(index = steps.size), GamepadRole.B)

        listOf(wizard.skip(redo), wizard.back(redo)).forEach {
            assertEquals(false, it.redoing)
            assertNull(it.jumpStart)
            assertEquals(0, it.index)
        }
    }
}
