package com.odininputmirror.ui.profile

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * For a full-screen scrim: a touch beside its window stops here instead of reaching the controls
 * underneath. Adds nothing the controller can focus.
 */
internal fun Modifier.blocksTouches(): Modifier = pointerInput(Unit) { detectTapGestures { } }
