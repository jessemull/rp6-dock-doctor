package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.repository.InputDeviceRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Reads the built-in pad's and each connected pad's layout whenever the controllers change, while
 * nothing waits on them, so the setup screens open without reading.
 */
internal class LayoutPrefetch(
    private val devices: InputDeviceRepository,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private var readFor: Any? = null
    private var reading: Job? = null

    fun onControllers(
        available: List<ControllerDevice>,
        manualInternalGuid: String?,
        manualInternalId: String? = null,
    ) {
        val key = Triple(available.map { it.path to it.name }, manualInternalGuid, manualInternalId)
        if (key == readFor) return
        readFor = key
        val previous = reading
        reading =
            scope.launch(io) {
                // One at a time: an older read finishing late would cache the pads that were there before.
                previous?.join()
                devices.forgetLayouts()
                devices.targetTraits()
                available.filter { !it.isInternal }.forEach { devices.readNodeLayout(it.path) }
            }
    }
}
