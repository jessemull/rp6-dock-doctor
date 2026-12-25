package com.odininputmirror.ui.profile

import com.odininputmirror.data.PadLayouts
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which way the setup screen draws the open controller, remembered per controller. */
class PadLayoutController(
    private val layouts: PadLayouts,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _layout = MutableStateFlow(PadLayout.OFFSET)
    val layout: StateFlow<PadLayout> = _layout.asStateFlow()

    private var key: String? = null

    /** Show the layout last chosen for the controller with mapping [key]. */
    suspend fun open(key: String) {
        this.key = key
        val symmetric = withContext(ioDispatcher) { layouts.isSymmetric(key) }
        _layout.value = if (symmetric) PadLayout.SYMMETRIC else PadLayout.OFFSET
    }

    fun set(layout: PadLayout) {
        val pad = key ?: return
        _layout.value = layout
        scope.launch(ioDispatcher) { layouts.setSymmetric(pad, layout == PadLayout.SYMMETRIC) }
    }

    fun close() {
        key = null
        _layout.value = PadLayout.OFFSET
    }
}
