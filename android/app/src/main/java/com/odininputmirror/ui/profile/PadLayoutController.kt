package com.odininputmirror.ui.profile

import com.odininputmirror.data.PadLayouts
import com.odininputmirror.domain.profile.FaceLink
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Which way the setup screen draws the open controller and its face buttons, remembered per controller. */
class PadLayoutController(
    private val layouts: PadLayouts,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _layout = MutableStateFlow(PadLayout.OFFSET)
    val layout: StateFlow<PadLayout> = _layout.asStateFlow()

    private var key: String? = null

    /** Show the layout last chosen for the controller with mapping [key]. */
    fun open(key: String) {
        this.key = key
        _layout.value = if (layouts.isSymmetric(key)) PadLayout.SYMMETRIC else PadLayout.OFFSET
    }

    fun set(layout: PadLayout) {
        val pad = key ?: return
        _layout.value = layout
        scope.launch(ioDispatcher) { layouts.setSymmetric(pad, layout == PadLayout.SYMMETRIC) }
    }

    /** Where the face buttons of controllers with mapping [key] sat when one was last read. */
    fun faces(key: String): FaceLink = layouts.faces(key)

    fun rememberFaces(
        key: String,
        link: FaceLink,
    ) = layouts.setFaces(key, link)

    fun close() {
        key = null
    }
}
