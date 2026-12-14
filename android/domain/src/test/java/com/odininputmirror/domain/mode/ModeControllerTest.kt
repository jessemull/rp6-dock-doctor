package com.odininputmirror.domain.mode

import com.odininputmirror.domain.model.PadMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeControllerTest {
  @Test
  fun undockedIsAlwaysHandheld() {
    assertEquals(
      PadMode.Handheld,
      ModeController.desiredMode(
        displayConnected = false,
        preferredPadPresent = true,
        manualForceTvPad = true,
        manualForceHandheld = false,
        autoEnabled = true,
      ),
    )
  }

  @Test
  fun autoDockedWithPadIsTvPad() {
    assertEquals(
      PadMode.TvPad,
      ModeController.desiredMode(
        displayConnected = true,
        preferredPadPresent = true,
        manualForceTvPad = false,
        manualForceHandheld = false,
        autoEnabled = true,
      ),
    )
  }

  @Test
  fun autoDockedWithoutPadIsPending() {
    assertEquals(
      PadMode.Pending,
      ModeController.desiredMode(
        displayConnected = true,
        preferredPadPresent = false,
        manualForceTvPad = false,
        manualForceHandheld = false,
        autoEnabled = true,
      ),
    )
  }

  @Test
  fun autoOffWhileDockedStaysHandheldUnlessForced() {
    assertEquals(
      PadMode.Handheld,
      ModeController.desiredMode(
        displayConnected = true,
        preferredPadPresent = true,
        manualForceTvPad = false,
        manualForceHandheld = false,
        autoEnabled = false,
      ),
    )
  }

  @Test
  fun manualTvPadWithoutPadIsPending() {
    assertEquals(
      PadMode.Pending,
      ModeController.desiredMode(
        displayConnected = true,
        preferredPadPresent = false,
        manualForceTvPad = true,
        manualForceHandheld = false,
        autoEnabled = false,
      ),
    )
  }

  @Test
  fun manualHandheldOverridesAutoWithPad() {
    assertEquals(
      PadMode.Handheld,
      ModeController.desiredMode(
        displayConnected = true,
        preferredPadPresent = true,
        manualForceTvPad = false,
        manualForceHandheld = true,
        autoEnabled = true,
      ),
    )
  }

  @Test
  fun manualForceFlagsFromOverride() {
    assertEquals(true to false, ModeController.manualForceFlags(PadMode.TvPad))
    assertEquals(false to true, ModeController.manualForceFlags(PadMode.Handheld))
    assertEquals(false to false, ModeController.manualForceFlags(null))
  }

  @Test
  fun toggleOverrideAlternatesTvAndHandheld() {
    assertEquals(PadMode.Handheld, ModeController.toggledManualOverride(PadMode.TvPad))
    assertEquals(PadMode.TvPad, ModeController.toggledManualOverride(PadMode.Handheld))
    assertEquals(PadMode.Handheld, ModeController.toggledManualOverride(PadMode.Pending))
  }
}